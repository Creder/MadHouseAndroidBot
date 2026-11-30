package madhouse.bot.ui.boss

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import madhouse.bot.data.BattleSnapshot

@Composable
fun BattleBar(
    battle: BattleSnapshot,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    val active = battle.active
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 6.dp,
    ) {
        Column(modifier = Modifier.navigationBarsPadding()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggle)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        if (active) "Сейчас в бою" else "Бой",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        if (active) battle.bossName.orEmpty() else "Сейчас нет активного боя",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null)
            }
            AnimatedVisibility(expanded) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    if (battle.bossHealth != null && battle.bossMaxHealth != null) {
                        Text("Здоровье босса: ${battle.bossHealth} / ${battle.bossMaxHealth}")
                    }
                    if (!battle.elapsedLabel.isNullOrBlank()) {
                        Text("В бою: ${battle.elapsedLabel}")
                    }
                    Text("Игроки:")
                    if (battle.participants.isEmpty()) {
                        Text("  —")
                    } else {
                        battle.participants.forEach { person ->
                            val hp = if (person.health != null && person.maxHealth != null) {
                                ", HP ${person.health}/${person.maxHealth}"
                            } else {
                                ""
                            }
                            val dmg = person.damageDealt?.let { ", урон $it" }.orEmpty()
                            val leader = if (person.leader) ", лидер" else ""
                            Text("  · ${person.name}$hp$dmg$leader")
                        }
                    }
                }
            }
            HorizontalDivider()
        }
    }
}