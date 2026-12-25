/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.e2e

import android.app.Activity
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import android.os.SystemClock
import android.text.Editable
import android.text.InputType
import android.text.Selection
import android.text.Spanned
import android.text.TextWatcher
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.RequiresApi
import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

@RequiresApi(Build.VERSION_CODES.R)
class E2eActivity : Activity() {
    private class Field(val inputType: Int, val imeOptions: Int = EditorInfo.IME_ACTION_DONE)

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var editor: EditText
    private var web: WebView? = null
    private var webState: JSONObject? = null
    private val suggestion = Any()
    private lateinit var stateFile: File
    private var fieldName = "text"
    private var nonce = ""
    private var lastState = ""
    private var actions = mutableListOf<Int>()
    private var keyboardShown = false
    private var ticks = 0
    private var clipTicks = 0
    private val clips = ArrayDeque<JSONObject>()

    private val publisher = object : Runnable {
        override fun run() {
            requestKeyboardOnce()
            copyNextClip()
            publish()
            handler.postDelayed(this, 50)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        fieldName = intent.getStringExtra("field") ?: "text"
        nonce = intent.getStringExtra("nonce") ?: ""
        val field = requireNotNull(FIELDS[fieldName]) { "unknown field $fieldName" }
        stateFile = File(filesDir, "e2e_state.json")
        if (fieldName == WEB_PAGE) {
            showWebPage()
            return
        }
        editor = EditText(this).apply {
            id = android.R.id.edit
            inputType = field.inputType
            imeOptions = field.imeOptions or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            setOnEditorActionListener { _, actionId, _ ->
                val isAction = actionId != EditorInfo.IME_NULL
                if (isAction) actions.add(actionId)
                isAction
            }
        }
        if (fieldName == "address") completeInline()
        show(editor)
        editor.requestFocus()
    }

    private fun show(vararg views: View) {
        val label = TextView(this).apply { text = fieldName }
        setContentView(
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                fitsSystemWindows = true
                addView(label)
                for (view in views) {
                    addView(view, LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                }
            }
        )
    }

    private fun completeInline() {
        editor.addTextChangedListener(object : TextWatcher {
            private var typed = ""

            override fun beforeTextChanged(text: CharSequence?, start: Int, count: Int, after: Int) = Unit

            override fun onTextChanged(text: CharSequence?, start: Int, before: Int, count: Int) = Unit

            override fun afterTextChanged(text: Editable) {
                handler.post {
                    val start = text.getSpanStart(suggestion)
                    val kept = if (start < 0) text.toString() else text.substring(0, start)
                    if (kept == typed) return@post
                    typed = kept
                    if (start >= 0) {
                        val end = text.getSpanEnd(suggestion)
                        text.removeSpan(suggestion)
                        text.delete(start, end)
                    }
                    val end = BaseInputConnection.getComposingSpanEnd(text)
                    if (end <= 0 || end != text.length) return@post
                    text.append(SUGGESTION)
                    text.setSpan(suggestion, end, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    Selection.setSelection(text, end, text.length)
                }
            }
        })
    }

    private fun showWebPage() {
        editor = EditText(this)
        val page = WebView(this)
        page.settings.javaScriptEnabled = true
        page.isFocusableInTouchMode = true
        page.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String) {
                view.postDelayed({ tap(view) }, 500)
            }
        }
        page.loadDataWithBaseURL(null, WEB_HTML, "text/html", "utf-8", null)
        val clear = Button(this).apply {
            text = "clear by script"
            isFocusable = false
            isAllCaps = false
            setOnClickListener { page.evaluateJavascript("document.getElementById('t').value=''", null) }
        }
        web = page
        show(clear, page)
        page.layoutParams.height = (200 * resources.displayMetrics.density).toInt()
        page.requestFocus()
    }

    private fun tap(view: WebView) {
        val now = SystemClock.uptimeMillis()
        val y = 40 * resources.displayMetrics.density
        for (action in intArrayOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val event = MotionEvent.obtain(now, now, action, view.width / 2f, y, 0)
            view.dispatchTouchEvent(event)
            event.recycle()
        }
    }

    override fun onResume() {
        super.onResume()
        handler.post(publisher)
    }

    override fun onPause() {
        handler.removeCallbacks(publisher)
        super.onPause()
    }

    private fun requestKeyboardOnce() {
        if (keyboardShown || !hasWindowFocus() || ticks++ % 10 != 0) return
        if (window.decorView.rootWindowInsets?.isVisible(WindowInsets.Type.ime()) == true) {
            keyboardShown = true
        } else {
            getSystemService(InputMethodManager::class.java).showSoftInput(web ?: editor, 0)
        }
    }

    private fun copyNextClip() {
        val request = File(filesDir, "e2e_clips.json")
        if (request.exists()) {
            val list = JSONArray(request.readText())
            for (i in 0 until list.length()) clips.add(list.getJSONObject(i))
            request.delete()
        }
        if (clips.isEmpty() || !hasWindowFocus() || clipTicks++ % 4 != 0) return
        val next = clips.removeFirst()
        val clip = ClipData.newPlainText("e2e", next.getString("text"))
        if (next.optBoolean("sensitive")) {
            clip.description.extras = PersistableBundle().apply {
                putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
            }
        }
        getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
    }

    private fun readWebPage(page: WebView) {
        page.evaluateJavascript("typeof state === 'function' ? state() : null") { result ->
            val json = JSONTokener(result).nextValue() as? String ?: return@evaluateJavascript
            webState = JSONObject(json)
        }
    }

    private fun editorState(state: JSONObject): JSONObject? {
        val page = web
        if (page == null) {
            val text = editor.text
            return state
                .put("text", text.toString())
                .put("composingStart", BaseInputConnection.getComposingSpanStart(text))
                .put("composingEnd", BaseInputConnection.getComposingSpanEnd(text))
                .put("selectionStart", editor.selectionStart)
                .put("selectionEnd", editor.selectionEnd)
        }
        readWebPage(page)
        val read = webState ?: return null
        val text = read.getString("value")
        val composing = read.getString("composing")
        val end = read.getInt("end")
        val composed = composing.isNotEmpty() && text.substring(0, end).endsWith(composing)
        return state
            .put("text", text)
            .put("composingStart", if (composed) end - composing.length else -1)
            .put("composingEnd", if (composed) end else -1)
            .put("selectionStart", read.getInt("start"))
            .put("selectionEnd", end)
    }

    private fun publish() {
        val insets = window.decorView.rootWindowInsets ?: return
        val editorState = editorState(JSONObject()) ?: return
        val state = editorState
            .put("nonce", nonce)
            .put("field", fieldName)
            .put("pendingClips", clips.size + if (File(filesDir, "e2e_clips.json").exists()) 1 else 0)
            .put("actions", actions.joinToString(","))
            .put("imeVisible", insets.isVisible(WindowInsets.Type.ime()))
            .put("width", window.decorView.width)
            .put("height", window.decorView.height)
            .put("density", resources.displayMetrics.density.toDouble())
            .toString()
        if (state == lastState) return
        val temp = File(filesDir, "e2e_state.tmp")
        temp.writeText(state)
        if (temp.renameTo(stateFile)) lastState = state
    }

    private companion object {
        val TEXT = InputType.TYPE_CLASS_TEXT
        const val WEB_PAGE = "web_page"
        const val SUGGESTION = "xample.com"
        const val WEB_HTML = """<!doctype html><meta name="viewport" content="width=device-width">
<textarea id="t" rows="5" style="width:95%"></textarea>
<script>
var composing = '';
var t = document.getElementById('t');
t.addEventListener('compositionupdate', function (e) { composing = e.data || ''; });
t.addEventListener('compositionend', function () { composing = ''; });
function state() {
  return JSON.stringify({value: t.value, composing: composing, start: t.selectionStart, end: t.selectionEnd});
}
</script>"""
        val FIELDS = mapOf(
            "text" to Field(TEXT),
            "multiline" to Field(TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE, EditorInfo.IME_ACTION_NONE),
            "send_multiline" to Field(TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE, EditorInfo.IME_ACTION_SEND),
            "bare_multiline" to Field(TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE, EditorInfo.IME_ACTION_UNSPECIFIED),
            "address" to Field(TEXT or InputType.TYPE_TEXT_VARIATION_URI, EditorInfo.IME_ACTION_GO),
            WEB_PAGE to Field(TEXT),
            "search" to Field(TEXT, EditorInfo.IME_ACTION_SEARCH),
            "nolearn" to Field(TEXT, EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING),
            "short_message" to Field(TEXT or InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE),
            "email_subject" to Field(TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_SUBJECT),
            "web_multiline" to Field(
                TEXT or InputType.TYPE_TEXT_VARIATION_WEB_EDIT_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE,
                EditorInfo.IME_ACTION_NONE
            ),
            "uri" to Field(TEXT or InputType.TYPE_TEXT_VARIATION_URI),
            "email" to Field(TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS),
            "long_message" to Field(TEXT or InputType.TYPE_TEXT_VARIATION_LONG_MESSAGE),
            "web_edit" to Field(TEXT or InputType.TYPE_TEXT_VARIATION_WEB_EDIT_TEXT),
            "person_name" to Field(TEXT or InputType.TYPE_TEXT_VARIATION_PERSON_NAME),
            "password" to Field(TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD),
            "visible_password" to Field(TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD),
            "web_password" to Field(TEXT or InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD),
            "number_password" to Field(InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD)
        )
    }
}
