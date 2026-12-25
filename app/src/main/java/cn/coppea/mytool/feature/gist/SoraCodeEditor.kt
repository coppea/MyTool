package cn.coppea.mytool.feature.gist

import android.graphics.Color
import android.graphics.Typeface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import io.github.rosemoe.sora.event.ContentChangeEvent
import io.github.rosemoe.sora.lang.EmptyLanguage
import io.github.rosemoe.sora.lang.analysis.AnalyzeManager
import io.github.rosemoe.sora.lang.analysis.SimpleAnalyzeManager
import io.github.rosemoe.sora.lang.styling.MappedSpans
import io.github.rosemoe.sora.lang.styling.Styles
import io.github.rosemoe.sora.lang.styling.TextStyle
import io.github.rosemoe.sora.widget.CodeEditor
import io.github.rosemoe.sora.widget.schemes.EditorColorScheme
import java.util.Locale

private class MochiSoraColorScheme(
    private val isDarkTheme: Boolean,
    private val primaryArgb: Int,
) : EditorColorScheme(isDarkTheme) {
    override fun applyDefault() {
        super.applyDefault()
        if (isDarkTheme) {
            setColor(WHOLE_BACKGROUND, Color.parseColor("#0A0A0C"))
            setColor(LINE_NUMBER_BACKGROUND, Color.parseColor("#0A0A0C"))
            setColor(LINE_DIVIDER, Color.parseColor("#1E1E22"))
            setColor(LINE_NUMBER, Color.parseColor("#545458"))
            setColor(LINE_NUMBER_CURRENT, Color.parseColor("#AEAEB2"))
            setColor(TEXT_NORMAL, Color.parseColor("#F5F5F7"))
            setColor(CURRENT_LINE, Color.parseColor("#16161A"))
            setColor(SELECTED_TEXT_BACKGROUND, Color.parseColor("#2A4A7F"))
            setColor(SELECTION_INSERT, primaryArgb)
            setColor(SELECTION_HANDLE, primaryArgb)
            setColor(SCROLL_BAR_THUMB, Color.parseColor("#48484A"))
            setColor(SCROLL_BAR_THUMB_PRESSED, Color.parseColor("#8E8E93"))
            setColor(COMMENT, Color.parseColor("#7D8590"))
            setColor(KEYWORD, Color.parseColor("#79C0FF"))
            setColor(ANNOTATION, Color.parseColor("#D2A8FF"))
            setColor(LITERAL, Color.parseColor("#A5D6FF"))
            setColor(IDENTIFIER_VAR, Color.parseColor("#56D364"))
            setColor(ATTRIBUTE_VALUE, Color.parseColor("#FFA657"))
        } else {
            setColor(WHOLE_BACKGROUND, Color.parseColor("#FFFFFF"))
            setColor(LINE_NUMBER_BACKGROUND, Color.parseColor("#F9F9FB"))
            setColor(LINE_DIVIDER, Color.parseColor("#E5E5EA"))
            setColor(LINE_NUMBER, Color.parseColor("#AEAEB2"))
            setColor(LINE_NUMBER_CURRENT, Color.parseColor("#3A3A3C"))
            setColor(TEXT_NORMAL, Color.parseColor("#1C1C1E"))
            setColor(CURRENT_LINE, Color.parseColor("#F2F2F7"))
            setColor(SELECTED_TEXT_BACKGROUND, Color.parseColor("#B4D5FE"))
            setColor(SELECTION_INSERT, primaryArgb)
            setColor(SELECTION_HANDLE, primaryArgb)
            setColor(SCROLL_BAR_THUMB, Color.parseColor("#C7C7CC"))
            setColor(SCROLL_BAR_THUMB_PRESSED, Color.parseColor("#8E8E93"))
            setColor(COMMENT, Color.parseColor("#6E7781"))
            setColor(KEYWORD, Color.parseColor("#0550AE"))
            setColor(ANNOTATION, Color.parseColor("#8250DF"))
            setColor(LITERAL, Color.parseColor("#0A3069"))
            setColor(IDENTIFIER_VAR, Color.parseColor("#116329"))
            setColor(ATTRIBUTE_VALUE, Color.parseColor("#953800"))
        }
    }
}

private class GistSimpleLanguage(
    fileName: String,
) : EmptyLanguage() {
    private val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
    private val mode = when (ext) {
        "yml", "yaml" -> Mode.YAML
        "m3u", "m3u8" -> Mode.M3U
        else -> Mode.PLAIN
    }
    private val analyzer = GistAnalyzeManager(mode)

    override fun getAnalyzeManager(): AnalyzeManager = analyzer

    override fun destroy() {
        analyzer.destroy()
    }

    private enum class Mode { YAML, M3U, PLAIN }

    private class GistAnalyzeManager(private val mode: Mode) : SimpleAnalyzeManager<Unit>() {
        override fun analyze(text: StringBuilder, delegate: Delegate<Unit>): Styles {
            val builder = MappedSpans.Builder()
            if (mode == Mode.PLAIN) {
                val lines = countLines(text)
                builder.determine((lines - 1).coerceAtLeast(0))
                builder.addNormalIfNull()
                return Styles(builder.build(), false)
            }

            var lineIdx = 0
            var pos = 0
            val len = text.length
            while (pos <= len && !delegate.isCancelled) {
                val nl = text.indexOf('\n', pos)
                val lineEnd = if (nl < 0) len else nl
                val contentEnd = if (lineEnd > pos && text[lineEnd - 1] == '\r') lineEnd - 1 else lineEnd
                if (contentEnd > pos) {
                    val line = text.substring(pos, contentEnd)
                    when (mode) {
                        Mode.YAML -> highlightYamlLine(builder, lineIdx, line)
                        Mode.M3U -> highlightM3uLine(builder, lineIdx, line)
                        Mode.PLAIN -> Unit
                    }
                }
                if (nl < 0) break
                pos = nl + 1
                lineIdx++
            }
            builder.determine(lineIdx.coerceAtLeast(0))
            builder.addNormalIfNull()
            return Styles(builder.build(), false)
        }

        private fun countLines(text: StringBuilder): Int {
            var count = 1
            for (i in 0 until text.length) {
                if (text[i] == '\n') count++
            }
            return count
        }

        private fun highlightYamlLine(builder: MappedSpans.Builder, lineIdx: Int, line: String) {
            val firstNonSpace = line.indexOfFirst { !it.isWhitespace() }
            if (firstNonSpace < 0) return
            if (line[firstNonSpace] == '#') {
                builder.addIfNeeded(lineIdx, 0, TextStyle.makeStyle(EditorColorScheme.COMMENT))
                return
            }

            var i = 0
            val n = line.length
            var atLineStart = firstNonSpace
            var emittedNormal = false

            while (i < n) {
                val c = line[i]
                // Quoted string
                if (c == '"' || c == '\'') {
                    val start = i
                    i++
                    var escaped = false
                    while (i < n) {
                        val sc = line[i]
                        if (escaped) escaped = false
                        else if (sc == '\\' && c == '"') escaped = true
                        else if (sc == c) {
                            i++
                            break
                        }
                        i++
                    }
                    builder.addIfNeeded(lineIdx, start, TextStyle.makeStyle(EditorColorScheme.LITERAL))
                    emittedNormal = false
                    continue
                }

                // Inline comment (preceded by whitespace)
                if (c == '#' && i > 0 && line[i - 1].isWhitespace()) {
                    builder.addIfNeeded(lineIdx, i, TextStyle.makeStyle(EditorColorScheme.COMMENT))
                    return
                }

                // Anchor (&name) or alias (*name)
                if ((c == '&' || c == '*') && i + 1 < n && isWordChar(line[i + 1])) {
                    val start = i
                    i++
                    while (i < n && isAnchorChar(line[i])) i++
                    builder.addIfNeeded(lineIdx, start, TextStyle.makeStyle(EditorColorScheme.ANNOTATION))
                    emittedNormal = false
                    continue
                }

                // Key before ':'
                if (isKeyStart(c)) {
                    val start = i
                    i++
                    while (i < n && isKeyChar(line[i])) i++
                    if (i < n && line[i] == ':' && (i + 1 == n || line[i + 1].isWhitespace())) {
                        builder.addIfNeeded(lineIdx, start, TextStyle.makeStyle(EditorColorScheme.KEYWORD))
                        builder.addIfNeeded(lineIdx, i, TextStyle.makeStyle(EditorColorScheme.TEXT_NORMAL))
                        i++
                        emittedNormal = true
                        continue
                    }
                    val word = line.substring(start, i)
                    if (word == "true" || word == "false") {
                        builder.addIfNeeded(lineIdx, start, TextStyle.makeStyle(EditorColorScheme.IDENTIFIER_VAR))
                        emittedNormal = false
                        continue
                    }
                    if (!emittedNormal && start >= atLineStart) {
                        builder.addIfNeeded(lineIdx, start, TextStyle.makeStyle(EditorColorScheme.TEXT_NORMAL))
                        emittedNormal = true
                    }
                    continue
                }

                // Standalone integer after separator
                if (c.isDigit() && (i == 0 || line[i - 1] in " :,[\t")) {
                    val start = i
                    while (i < n && line[i].isDigit()) i++
                    if (i == n || line[i] in " ,}]\t") {
                        builder.addIfNeeded(lineIdx, start, TextStyle.makeStyle(EditorColorScheme.ATTRIBUTE_VALUE))
                        emittedNormal = false
                        continue
                    }
                }

                if (!emittedNormal) {
                    builder.addIfNeeded(lineIdx, i, TextStyle.makeStyle(EditorColorScheme.TEXT_NORMAL))
                    emittedNormal = true
                }
                i++
            }
        }

        private fun highlightM3uLine(builder: MappedSpans.Builder, lineIdx: Int, line: String) {
            val trimmed = line.trimStart()
            when {
                trimmed.startsWith("#EXT", ignoreCase = true) -> {
                    builder.addIfNeeded(lineIdx, 0, TextStyle.makeStyle(EditorColorScheme.KEYWORD))
                }
                trimmed.startsWith("#") -> {
                    builder.addIfNeeded(lineIdx, 0, TextStyle.makeStyle(EditorColorScheme.COMMENT))
                }
                trimmed.startsWith("http://", ignoreCase = true) ||
                    trimmed.startsWith("https://", ignoreCase = true) -> {
                    builder.addIfNeeded(lineIdx, 0, TextStyle.makeStyle(EditorColorScheme.LITERAL))
                }
            }
        }

        private fun isWordChar(c: Char): Boolean = c.isLetterOrDigit() || c == '_' || c == '-'
        private fun isAnchorChar(c: Char): Boolean = c.isLetterOrDigit() || c == '_' || c == '-'
        private fun isKeyStart(c: Char): Boolean = c.isLetter() || c == '_'
        private fun isKeyChar(c: Char): Boolean = c.isLetterOrDigit() || c == '_' || c == '-'
    }
}

private class SoraEditorBridge {
    var editor: CodeEditor? = null
    var lastEmitted: String = ""
    var applyingExternal: Boolean = false
    var lastIsDark: Boolean? = null
    var lastPrimaryArgb: Int? = null
    var lastFileName: String? = null
    var lastJumpToken: Int = -1
}

@Composable
fun SoraCodeEditor(
    text: String,
    fileName: String,
    isDark: Boolean,
    primaryArgb: Int,
    readOnly: Boolean,
    wordWrap: Boolean,
    jumpRequest: Pair<Int, Int>?, // (lineIndex, token)
    onTextChange: (String) -> Unit,
    onEditorReady: (CodeEditor) -> Unit,
    modifier: Modifier = Modifier,
) {
    val bridge = remember { SoraEditorBridge() }
    val currentOnTextChange by rememberUpdatedState(onTextChange)
    val currentOnEditorReady by rememberUpdatedState(onEditorReady)

    DisposableEffect(Unit) {
        onDispose {
            bridge.editor?.release()
            bridge.editor = null
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { context ->
            CodeEditor(context).apply {
                setTypefaceText(Typeface.MONOSPACE)
                setTypefaceLineNumber(Typeface.MONOSPACE)
                setTextSize(13f)
                setWordwrap(wordWrap)
                setEditable(!readOnly)
                colorScheme = MochiSoraColorScheme(isDark, primaryArgb)
                setEditorLanguage(GistSimpleLanguage(fileName))
                bridge.lastIsDark = isDark
                bridge.lastPrimaryArgb = primaryArgb
                bridge.lastFileName = fileName
                bridge.applyingExternal = true
                try {
                    setText(text)
                    bridge.lastEmitted = text
                } finally {
                    bridge.applyingExternal = false
                }

                subscribeEvent(ContentChangeEvent::class.java) { event, _ ->
                    if (event.action == ContentChangeEvent.ACTION_SET_NEW_TEXT || bridge.applyingExternal) {
                        return@subscribeEvent
                    }
                    val updated = this.text.toString()
                    bridge.lastEmitted = updated
                    currentOnTextChange(updated)
                }

                bridge.editor = this
                currentOnEditorReady(this)
            }
        },
        update = { editor ->
            if (bridge.lastIsDark != isDark || bridge.lastPrimaryArgb != primaryArgb) {
                editor.colorScheme = MochiSoraColorScheme(isDark, primaryArgb)
                bridge.lastIsDark = isDark
                bridge.lastPrimaryArgb = primaryArgb
            }
            if (bridge.lastFileName != fileName) {
                editor.setEditorLanguage(GistSimpleLanguage(fileName))
                bridge.lastFileName = fileName
            }
            if (editor.isEditable == readOnly) {
                editor.setEditable(!readOnly)
            }
            if (editor.isWordwrap != wordWrap) {
                editor.setWordwrap(wordWrap)
            }
            if (text != bridge.lastEmitted && editor.text.toString() != text) {
                bridge.applyingExternal = true
                try {
                    editor.setText(text)
                    bridge.lastEmitted = text
                } finally {
                    bridge.applyingExternal = false
                }
            }
            if (jumpRequest != null && jumpRequest.second != bridge.lastJumpToken) {
                bridge.lastJumpToken = jumpRequest.second
                val maxLine = (editor.lineCount - 1).coerceAtLeast(0)
                val targetLine = jumpRequest.first.coerceIn(0, maxLine)
                editor.jumpToLine(targetLine)
            }
        },
    )
}
