package dev.heyari.ari.ui.conversation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.heyari.ari.R
import uniffi.ari_ffi.FfiDayPart
import uniffi.ari_ffi.FfiSuggestion
import uniffi.ari_ffi.FfiWelcome
import uniffi.ari_ffi.FfiWelcomeFace

/**
 * Adaptive empty state for the conversation home screen. Shown in place of
 * the message list when there's no conversation yet. The engine's [welcome]
 * picks one of two faces:
 *
 *  - [FfiWelcomeFace.BARE]: no skills installed, or only assistant skills.
 *    Leads with a "Hi, I'm Ari" intro and a Browse-skills call-to-action
 *    card, plus a nudge that the user can just start typing.
 *  - [FfiWelcomeFace.READY]: at least one other skill installed. Shows a
 *    greeting, by name and part of the day once the engine knows the name,
 *    and the engine's suggestions as chips. Tapping a chip submits it
 *    immediately as a turn.
 *
 * All copy comes from string resources so the whole surface is translatable.
 * Colours are M3 roles only — Dynamic Material You is preserved.
 */
@Composable
fun EmptyState(
    welcome: FfiWelcome,
    onChip: (String) -> Unit,
    onBrowseSkills: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        when (welcome.face) {
            FfiWelcomeFace.BARE -> {
                Text(
                    text = stringResource(R.string.empty_firstrun_title),
                    style = MaterialTheme.typography.headlineMedium,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.empty_firstrun_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(20.dp))
                Card(
                    onClick = onBrowseSkills,
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    ),
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("✨  ", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = stringResource(R.string.empty_firstrun_cta),
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.weight(1f),
                        )
                        Text("→", style = MaterialTheme.typography.titleMedium)
                    }
                }
                Spacer(Modifier.height(14.dp))
                Text(
                    text = stringResource(R.string.empty_firstrun_or),
                    style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            FfiWelcomeFace.READY -> {
                Text(
                    text = greetingText(welcome),
                    style = MaterialTheme.typography.headlineMedium,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.empty_setup_sub),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(20.dp))
                val rememberName = stringResource(R.string.empty_chip_remember_name)
                val chips = welcome.suggestions.map {
                    when (it) {
                        is FfiSuggestion.RememberName -> rememberName
                        is FfiSuggestion.Example -> it.text
                    }
                }
                SuggestionChips(chips = chips, onChip = onChip)
            }
        }
    }
}

/**
 * Wrapping row of suggestion chips. Uses Compose Foundation's [FlowRow]
 * (matching the capabilities row in the skill detail screen) so chips wrap
 * onto new lines on narrow devices rather than overflowing the edge.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SuggestionChips(chips: List<String>, onChip: (String) -> Unit) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for (chip in chips) {
            SuggestionChip(
                onClick = { onChip(chip) },
                label = { Text(chip) },
            )
        }
    }
}

/**
 * The greeting as translatable text: a plain "Hi, I'm Ari" until the engine
 * knows the user's name, then the part of the day's greeting with the name.
 */
@Composable
private fun greetingText(welcome: FfiWelcome): String {
    val name = welcome.name ?: return stringResource(R.string.empty_greeting_anon)
    return when (welcome.dayPart) {
        FfiDayPart.MORNING -> stringResource(R.string.empty_greeting_morning, name)
        FfiDayPart.AFTERNOON -> stringResource(R.string.empty_greeting_afternoon, name)
        FfiDayPart.EVENING -> stringResource(R.string.empty_greeting_evening, name)
    }
}
