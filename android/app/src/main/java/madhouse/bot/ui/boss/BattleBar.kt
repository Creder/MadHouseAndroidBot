package madhouse.bot.ui.boss

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import madhouse.bot.ui.fmtCount

@Composable
fun BattleBar(
    battle: BattleSnapshot,
    myNickname: String,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    val myName = myNickname.trim()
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
                    if (active) {
                        val header = battleHeaderLine(battle)
                        if (header.isNotBlank()) {
                            Text(
                                header,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                    }
                }
                Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null)
            }
            AnimatedVisibility(expanded) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    if (battle.bossHealth != null && battle.bossMaxHealth != null) {
                        Text(
                            "Здоровье босса: ${fmtCount(battle.bossHealth.toLong())} / ${
                                fmtCount(battle.bossMaxHealth.toLong())
                            }",
                        )
                    }
                    if (!battle.elapsedLabel.isNullOrBlank()) {
                        Text("В бою: ${battle.elapsedLabel}")
                    }
                    Text("Игроки:")
                    if (battle.participants.isEmpty()) {
                        Text("  —")
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 180.dp)
                                .verticalScroll(rememberScrollState()),
                        ) {
                            battle.participants.forEach { person ->
                                val wounded = person.health == 0
                                val isSelf = myName.isNotEmpty() &&
                                    person.name.equals(myName, ignoreCase = true)
                                val dmg = person.damageDealt?.let { ", урон ${fmtCount(it.toLong())}" }.orEmpty()
                                val leader = if (person.leader) ", лидер" else ""
                                val mark = person.rank?.let { "$it." } ?: "·"
                                val suffix = buildString {
                                    if (isSelf) append(", ты")
                                    if (wounded) append(", ранен")
                                    append(dmg)
                                    append(leader)
                                }
                                val shape = RoundedCornerShape(6.dp)
                                val lineColor = when {
                                    wounded -> MaterialTheme.colorScheme.onErrorContainer
                                    isSelf -> MaterialTheme.colorScheme.onPrimaryContainer
                                    else -> MaterialTheme.colorScheme.onSurface
                                }
                                val rowBackground = Modifier.then(
                                    when {
                                        wounded -> Modifier.background(
                                            MaterialTheme.colorScheme.errorContainer,
                                            shape,
                                        )
                                        isSelf -> Modifier.background(
                                            MaterialTheme.colorScheme.primaryContainer,
                                            shape,
                                        )
                                        else -> Modifier
                                    },
                                )
                                val rowBorder = if (isSelf) {
                                    Modifier.border(
                                        2.dp,
                                        MaterialTheme.colorScheme.primary,
                                        shape,
                                    )
                                } else {
                                    Modifier
                                }
                                val padded = isSelf || wounded
                                Text(
                                    text = "  $mark ${person.name}$suffix",
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 2.dp)
                                        .then(rowBackground)
                                        .then(rowBorder)
                                        .padding(
                                            horizontal = if (padded) 8.dp else 0.dp,
                                            vertical = 4.dp,
                                        ),
                                    color = lineColor,
                                    fontWeight = if (isSelf || wounded) {
                                        FontWeight.SemiBold
                                    } else {
                                        FontWeight.Normal
                                    },
                                )
                            }
                        }
                    }
                }
            }
            HorizontalDivider()
        }
    }
}

private fun battleHeaderLine(battle: BattleSnapshot): String {
    val parts = mutableListOf<String>()
    if (battle.bossHealth != null && battle.bossMaxHealth != null) {
        parts.add("${fmtCount(battle.bossHealth.toLong())} / ${fmtCount(battle.bossMaxHealth.toLong())}")
    } else if (battle.bossHealth != null) {
        parts.add(fmtCount(battle.bossHealth.toLong()))
    }
    val n = battle.participants.size
    if (n > 0) parts.add(playersWord(n))
    return parts.joinToString(" · ")
}

private fun playersWord(count: Int): String {
    val mod100 = count % 100
    val mod10 = count % 10
    val word = when {
        mod100 in 11..14 -> "игроков"
        mod10 == 1 -> "игрок"
        mod10 in 2..4 -> "игрока"
        else -> "игроков"
    }
    return "$count $word"
}