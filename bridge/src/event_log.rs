use serde::{Deserialize, Serialize};
use serde_json::Value;
use std::collections::VecDeque;
use std::sync::Mutex;
use std::time::{SystemTime, UNIX_EPOCH};
use tokio::sync::broadcast;

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "snake_case")]
pub enum EventKind {
    Acp,
    BridgeStatus,
    ReplayComplete,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct BridgeEvent {
    pub seq: u64,
    pub ts: u64,
    pub kind: EventKind,
    pub payload: Value,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ReplaySnapshot {
    pub events: Vec<BridgeEvent>,
    pub latest_seq: u64,
    pub buffered_from: u64,
    pub gap_detected: bool,
}

struct InnerLog {
    next_seq: u64,
    capacity: usize,
    buffer: VecDeque<BridgeEvent>,
}

/// Thread-safe monotonic event log backing mobile reconnect replay (`last_seq`).
pub struct EventLog {
    inner: Mutex<InnerLog>,
    tx: broadcast::Sender<BridgeEvent>,
}

impl EventLog {
    pub fn new(capacity: usize) -> Self {
        let cap = capacity.max(64);
        let (tx, _) = broadcast::channel(cap.min(1024));
        Self {
            inner: Mutex::new(InnerLog {
                next_seq: 1,
                capacity: cap,
                buffer: VecDeque::with_capacity(cap),
            }),
            tx,
        }
    }

    pub fn push(&self, kind: EventKind, payload: Value) -> BridgeEvent {
        let event = {
            let mut guard = self.inner.lock().unwrap_or_else(|e| e.into_inner());
            let seq = guard.next_seq;
            guard.next_seq += 1;
            let event = BridgeEvent {
                seq,
                ts: now_millis(),
                kind,
                payload,
            };
            if guard.buffer.len() >= guard.capacity {
                guard.buffer.pop_front();
            }
            guard.buffer.push_back(event.clone());
            event
        };
        let _ = self.tx.send(event.clone());
        event
    }

    /// Subscribe to live events and atomically snapshot all buffered events with `seq > last_seq`.
    pub fn subscribe_and_replay(
        &self,
        last_seq: u64,
    ) -> (ReplaySnapshot, broadcast::Receiver<BridgeEvent>) {
        // Subscribe BEFORE reading the ring buffer so no event can slip between replay and live stream.
        let rx = self.tx.subscribe();
        let guard = self.inner.lock().unwrap_or_else(|e| e.into_inner());
        let latest_seq = guard.next_seq.saturating_sub(1);
        let buffered_from = guard.buffer.front().map(|e| e.seq).unwrap_or(0);
        let gap_detected = last_seq > 0 && buffered_from > 0 && last_seq + 1 < buffered_from;

        let events = guard
            .buffer
            .iter()
            .filter(|e| e.seq > last_seq)
            .cloned()
            .collect();

        (
            ReplaySnapshot {
                events,
                latest_seq,
                buffered_from,
                gap_detected,
            },
            rx,
        )
    }

    pub fn stats(&self) -> (u64, u64, usize) {
        let guard = self.inner.lock().unwrap_or_else(|e| e.into_inner());
        let latest_seq = guard.next_seq.saturating_sub(1);
        let buffered_from = guard.buffer.front().map(|e| e.seq).unwrap_or(0);
        (buffered_from, latest_seq, guard.buffer.len())
    }
}

pub fn now_millis() -> u64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_millis() as u64)
        .unwrap_or(0)
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    #[test]
    fn replays_missed_events_and_detects_overflow_gap() {
        let log = EventLog::new(64);
        for i in 1..=70 {
            log.push(EventKind::Acp, json!({ "n": i }));
        }

        let (snap_recent, _rx) = log.subscribe_and_replay(65);
        assert!(!snap_recent.gap_detected);
        assert_eq!(snap_recent.latest_seq, 70);
        assert_eq!(snap_recent.events.len(), 5);
        assert_eq!(snap_recent.events[0].seq, 66);

        let (snap_old, _rx2) = log.subscribe_and_replay(2);
        assert!(snap_old.gap_detected);
        assert_eq!(snap_old.buffered_from, 7);
        assert_eq!(snap_old.events.len(), 64);
    }
}
