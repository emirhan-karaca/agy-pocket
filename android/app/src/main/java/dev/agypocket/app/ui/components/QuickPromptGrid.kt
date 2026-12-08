package dev.agypocket.app.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

private data class QuickPrompt(
    val title: String,
    val prompt: String
)

private val quickPrompts = listOf(
    QuickPrompt(
        title = "Projeyi incele",
        prompt = "Bu projeyi analiz et. Önce mimariyi çıkar, sonra en önemli üç geliştirmeyi öner."
    ),
    QuickPrompt(
        title = "Hatayı bul",
        prompt = "Projeyi kontrol et ve derleme veya çalışma zamanı hatalarını bul. Değişiklik yapmadan önce planını yaz."
    ),
    QuickPrompt(
        title = "Test ekle",
        prompt = "Mevcut kritik akışları belirle ve eksik testleri ekle. Önce hangi testleri ekleyeceğini açıkla."
    ),
    QuickPrompt(
        title = "UI iyileştir",
        prompt = "Mevcut ekranları incele. Mobil kullanılabilirliği iyileştirecek değişiklikleri planla ve uygula."
    )
)

@Composable
fun QuickPromptGrid(
    onPromptSelected: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        quickPrompts.chunked(2).forEach { rowPrompts ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                rowPrompts.forEach { item ->
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 84.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .clickable {
                                onPromptSelected(item.prompt)
                            },
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = item.title,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )

                            Text(
                                text = item.prompt,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
            }
        }
    }
}
