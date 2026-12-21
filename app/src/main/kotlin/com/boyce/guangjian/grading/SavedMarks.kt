package com.boyce.guangjian.grading

import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.boyce.guangjian.R
import kotlinx.coroutines.*
import java.io.File

internal fun savedMarkFiles(filesDir: File) =
    PhotoPresetFiles(File(filesDir, "saved-marks"), markOnly = true)

internal fun Edits.withSavedMark(saved: Edits, pairFrame: Boolean): Edits =
    copy(mark = saved.mark, frame = if (pairFrame) saved.frame else frame)

@Composable
internal fun SavedMarksDialog(
    edits: Edits,
    pairFrame: Boolean,
    apply: (Edits) -> Unit,
    close: () -> Unit
) {
    val context = LocalContext.current
    val files = remember { savedMarkFiles(context.filesDir) }
    val matcher = remember { BrandMatcher(context.assets) }
    val scope = rememberCoroutineScope()
    var names by remember { mutableStateOf<List<String>?>(null) }
    var busy by remember { mutableStateOf(false) }
    var listFailed by remember { mutableStateOf(false) }
    var draft by rememberSaveable { mutableStateOf<String?>(null) }
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }

    fun notify(message: Int) = Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    fun <T> runTask(error: Int, io: () -> T, done: (T) -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                done(withContext(Dispatchers.IO) { io() })
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (names != null) notify(error)
            } catch (_: OutOfMemoryError) {
                notify(R.string.grade_memory)
            } finally {
                listFailed = names == null
                busy = false
            }
        }
    }
    fun refresh() {
        listFailed = false
        runTask(R.string.saved_marks_list_error, files::names) { names = it }
    }
    LaunchedEffect(files) { refresh() }

    val entries = names
    val ready = !busy && entries != null
    val name = draft?.trim().orEmpty()
    val clash = entries?.contains(name) == true
    val removal = deleting
    fun dismiss() {
        if (busy) return
        when {
            draft != null -> draft = null
            removal != null -> deleting = null
            else -> close()
        }
    }

    AlertDialog(
        onDismissRequest = ::dismiss,
        title = {
            Text(stringResource(when {
                draft != null -> R.string.saved_marks_save
                removal != null -> R.string.saved_marks_delete
                else -> R.string.saved_marks_title
            }))
        },
        text = {
            Column {
                if (busy || entries == null && !listFailed) LinearProgressIndicator(Modifier.fillMaxWidth())
                when {
                    draft != null -> Column(Modifier.verticalScroll(rememberScrollState())) {
                        OutlinedTextField(draft.orEmpty(), { if (it.length <= 40) draft = it },
                            enabled = !busy, singleLine = true, modifier = Modifier.fillMaxWidth(),
                            label = { Text(stringResource(R.string.saved_marks_name)) })
                        if (clash) Text(stringResource(R.string.saved_marks_conflict),
                            color = MaterialTheme.colorScheme.primary)
                        Text(stringResource(R.string.saved_marks_privacy), Modifier.padding(top = 8.dp),
                            style = MaterialTheme.typography.bodySmall)
                    }
                    removal != null -> Text(stringResource(R.string.saved_marks_remove, removal))
                    entries != null -> LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
                        item {
                            Text(stringResource(if (pairFrame) R.string.saved_marks_pair else R.string.saved_marks_keep),
                                style = MaterialTheme.typography.bodySmall)
                            Button({ draft = "" }, Modifier.fillMaxWidth().padding(vertical = 8.dp),
                                enabled = ready) { Text(stringResource(R.string.saved_marks_save)) }
                            if (entries.isEmpty()) Text(stringResource(R.string.saved_marks_empty))
                        }
                        items(entries, key = { it }) { entry ->
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(entry, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                                TextButton({
                                    runTask(R.string.saved_marks_load_error,
                                        { files.load(entry).identifyLogo(matcher).edits }) { saved ->
                                        val next = edits.withSavedMark(saved, pairFrame)
                                        if (next.mark.requested(StampField.LOCATION, next.frame.mat))
                                            notify(R.string.saved_marks_location)
                                        apply(next)
                                        close()
                                    }
                                }, enabled = ready) { Text(stringResource(R.string.preset_apply)) }
                                IconButton({ deleting = entry }, enabled = ready) {
                                    Icon(Icons.Default.DeleteOutline, stringResource(R.string.saved_marks_delete_name, entry))
                                }
                            }
                        }
                    }
                    listFailed -> Text(stringResource(R.string.saved_marks_list_error))
                }
            }
        },
        confirmButton = {
            when {
                draft != null -> TextButton({
                    runTask(R.string.saved_marks_save_error, { files.save(PhotoPreset(name, edits)) }) {
                        names = (names.orEmpty() + name).distinct().sorted()
                        draft = null
                        notify(R.string.saved_marks_saved)
                    }
                }, enabled = ready && name.isNotBlank() && name.none(Char::isISOControl)) {
                    Text(stringResource(if (clash) R.string.preset_replace else R.string.preset_ok))
                }
                removal != null -> TextButton({
                    runTask(R.string.saved_marks_delete_error, { files.delete(removal) }) {
                        names = names.orEmpty() - removal
                        deleting = null
                    }
                }, enabled = ready) {
                    Text(stringResource(R.string.preset_delete), color = MaterialTheme.colorScheme.error)
                }
                listFailed -> TextButton(::refresh) { Text(stringResource(R.string.saved_marks_retry)) }
                else -> TextButton(::dismiss, enabled = !busy) { Text(stringResource(R.string.grade_close)) }
            }
        },
        dismissButton = {
            if (draft != null || removal != null || listFailed) {
                TextButton(::dismiss, enabled = !busy) { Text(stringResource(R.string.grade_cancel)) }
            }
        }
    )
}
