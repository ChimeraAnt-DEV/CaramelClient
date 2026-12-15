package org.chimeramc.client.ui.compose.caramel.launcher

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.chimeramc.client.R
import org.chimeramc.client.core.replay.PacketReplayFile
import org.chimeramc.client.core.replay.PacketReplaySettings
import org.chimeramc.client.ui.compose.caramel.C
import org.chimeramc.client.ui.compose.caramel.GlassPanel
import org.chimeramc.client.ui.compose.caramel.T
import java.io.File
import java.text.DateFormat
import java.util.Date

/**
 * The Replay tab: the recording switch, and what has been recorded.
 *
 * <p>The list is read from the header of each file, not from a database, because the recorder is the
 * only writer and a database beside the files is a second source of truth that can disagree with
 * them. A file that does not parse is still listed, with the reason, rather than hidden: a
 * recording that cannot be read is exactly what a user needs to see.
 */
@Composable
fun CaramelReplayTabScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var enabled by remember { mutableStateOf(PacketReplaySettings.isEnabled(context)) }
    var status by remember { mutableStateOf("") }
    var recordings by remember { mutableStateOf<List<Pair<File, PacketReplayFile.Summary?>>>(emptyList()) }
    var reload by remember { mutableStateOf(0) }

    LaunchedEffect(reload) {
        recordings = readRecordings(PacketReplaySettings.directory(context))
    }

    Column(
        modifier.fillMaxSize().padding(4.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Column(Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.caramel_replay_title), style = T.Display)
            Text(stringResource(R.string.caramel_replay_sub), style = T.Body)
        }

        GlassPanel(Modifier.fillMaxWidth(), RoundedCornerShape(18.dp), elevation = 6.dp) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.caramel_replay_record_title), style = T.Subtitle)
                    Text(
                        stringResource(R.string.caramel_replay_record_desc),
                        style = T.Body,
                        color = C.Caption,
                    )
                    if (status.isNotEmpty()) {
                        Text(status, style = T.Body, color = C.Red)
                    }
                }
                Switch(
                    checked = enabled,
                    onCheckedChange = { next ->
                        enabled = next
                        val error = PacketReplaySettings.setEnabled(context, next)
                        status = error
                    },
                )
            }
        }

        if (recordings.isEmpty()) {
            EmptyState(
                stringResource(R.string.caramel_replay_empty_title),
                stringResource(R.string.caramel_replay_empty_body),
                Modifier.fillMaxWidth().weight(1f),
                icon = Icons.Rounded.Videocam,
            )
        } else {
            LazyColumn(
                Modifier.fillMaxWidth().weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(recordings, key = { it.first.absolutePath }) { (file, summary) ->
                    RecordingRow(file, summary, onDelete = {
                        file.delete()
                        reload += 1
                    })
                }
            }
        }
    }
}

@Composable
private fun RecordingRow(
    file: File,
    summary: PacketReplayFile.Summary?,
    onDelete: () -> Unit,
) {
    GlassPanel(Modifier.fillMaxWidth(), RoundedCornerShape(14.dp), elevation = 4.dp) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    summary?.worldName?.takeIf { it.isNotEmpty() }
                        ?: stringResource(R.string.caramel_replay_unknown_world),
                    style = T.Subtitle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    if (summary == null) {
                        stringResource(R.string.caramel_replay_unreadable, file.name)
                    } else {
                        val date = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
                            .format(Date(summary.startUnixMillis))
                        val seconds = summary.durationMillis() / 1000
                        stringResource(
                            R.string.caramel_replay_row_detail,
                            date,
                            seconds / 60,
                            seconds % 60,
                            summary.recordCount,
                        )
                    },
                    style = T.Body,
                    color = C.Caption,
                )
            }
            Text(
                stringResource(R.string.caramel_replay_delete),
                style = T.Body,
                color = C.Red,
                modifier = Modifier.padding(start = 12.dp).clickable { onDelete() },
            )
        }
    }
}

/** Sorted newest first; an unreadable file sorts last so it does not push good rows down. */
private fun readRecordings(directory: File): List<Pair<File, PacketReplayFile.Summary?>> {
    val files = directory.listFiles { f -> f.isFile && f.name.endsWith(".crpl") } ?: return emptyList()
    return files
        .map { it to runCatching { PacketReplayFile.readHeader(it) }.getOrNull() }
        .sortedWith(
            compareByDescending<Pair<File, PacketReplayFile.Summary?>> { it.second != null }
                .thenByDescending { it.second?.startUnixMillis ?: 0L },
        )
}
