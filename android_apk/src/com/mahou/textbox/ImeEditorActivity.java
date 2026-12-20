package com.mahou.textbox;

import android.annotation.SuppressLint;
import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.widget.FrameLayout;
import android.view.ViewGroup;
import android.widget.Toast;
import androidx.core.content.IntentCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import org.json.JSONObject;

/** One caption composer displayed above either the phone keyboard or the built-in keys. */
public class ImeEditorActivity extends Activity {
    private static final int REQUEST_RECORD_AUDIO = 8021;
    private static final String EXTRA_DIRECT = "directSend";
    private static final String EXTRA_CHAT = "originalChat";
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private WebView webView;
    private FrameLayout editorRoot;
    private boolean returning;
    private volatile boolean builtInKeyboard;
    private boolean directSend;
    private QqSendAccessibilityService.ChatTarget originalChat;
    private final long keyboardDeadline = SystemClock.uptimeMillis() + 650L;
    private boolean voicePreparing;
    private boolean voiceListening;
    private OfflineSpeechInput voiceInput;

    @Override @SuppressLint("SetJavaScriptEnabled") protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        MahouInputMethodService.setCaptionEditorOpen(true);
        builtInKeyboard = InputMethodSupport.useBuiltInTextKeyboard(this);
        directSend = getIntent().getBooleanExtra(EXTRA_DIRECT, false);
        originalChat = IntentCompat.getParcelableExtra(getIntent(), EXTRA_CHAT, QqSendAccessibilityService.ChatTarget.class);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        FrameLayout root = new FrameLayout(this);
        editorRoot = root;
        setContentView(root);
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, insets) -> {
            androidx.core.graphics.Insets padding = insets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.ime());
            view.setPadding(padding.left, padding.top, padding.right, padding.bottom);
            return WindowInsetsCompat.CONSUMED;
        });
        ViewCompat.requestApplyInsets(root);
        voiceInput = new OfflineSpeechInput(this);
        createEditorWebView();
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void createEditorWebView() {
        if (isFinishing() || editorRoot == null || webView != null) return;
        WebView view = new WebView(this);
        webView = view;
        WebSettings settings = view.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setAllowFileAccessFromFileURLs(false);
        settings.setAllowUniversalAccessFromFileURLs(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setBlockNetworkLoads(true);
        view.setBackgroundColor(0);
        view.addJavascriptInterface(new EditorBridge(), "AndroidBridge");
        view.setWebViewClient(LocalWebContent.createClient(this, () -> initializeEditor(view), new LocalWebContent.WebViewLifecycleListener() {
            @Override public void onMainFrameError(String url, int errorCode, String description) {
                Log.e("MahouWebView", "caption editor page error " + errorCode + " " + description + " url=" + url);
            }

            @Override public boolean onRenderProcessGone(WebView failed, boolean didCrash) {
                Log.e("MahouWebView", "caption editor renderer exited; crashed=" + didCrash);
                mainHandler.post(() -> replaceEditorWebView(failed));
                return true;
            }
        }));
        editorRoot.addView(view, new FrameLayout.LayoutParams(-1, -1));
        view.loadUrl(LocalWebContent.ORIGIN + "/assets/ime-editor.html");
    }

    private void initializeEditor(WebView view) {
        if (webView != view || isFinishing()) return;
        if (!builtInKeyboard && InputMethodSupport.isSelected(this)) {
            if (SystemClock.uptimeMillis() < keyboardDeadline) {
                mainHandler.postDelayed(() -> initializeEditor(view), 60L);
                return;
            }
            builtInKeyboard = true;
        }
        if (!builtInKeyboard) view.requestFocus();
        view.evaluateJavascript("window.initializeImeEditor&&window.initializeImeEditor();", ignored -> {
            if (!builtInKeyboard && webView == view && !isFinishing()) {
                getSystemService(InputMethodManager.class).showSoftInput(view, InputMethodManager.SHOW_IMPLICIT);
            }
        });
    }

    private void replaceEditorWebView(WebView failed) {
        if (webView != failed) return;
        if (failed.getParent() instanceof ViewGroup) ((ViewGroup) failed.getParent()).removeView(failed);
        failed.removeJavascriptInterface("AndroidBridge");
        failed.stopLoading();
        failed.destroy();
        webView = null;
        if (!isFinishing()) createEditorWebView();
    }

    @Override protected void onDestroy() {
        mainHandler.removeCallbacksAndMessages(null);
        if (voiceInput != null) {
            voiceInput.close();
            voiceInput = null;
        }
        if (webView != null) {
            if (webView.getParent() instanceof ViewGroup) ((ViewGroup) webView.getParent()).removeView(webView);
            webView.removeJavascriptInterface("AndroidBridge");
            webView.destroy();
            webView = null;
        }
        editorRoot = null;
        MahouInputMethodService.setCaptionEditorOpen(false);
        super.onDestroy();
    }

    @Override protected void onResume() {
        super.onResume();
        if (webView == null) createEditorWebView();
        if (webView != null) webView.onResume();
        finishIfImageKeyboardSelected();
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) finishIfImageKeyboardSelected();
    }

    private void finishIfImageKeyboardSelected() {
        if (returning && InputMethodSupport.isSelected(this)) finish();
    }

    private void closeEditor() {
        if (!builtInKeyboard && !InputMethodSupport.isSelected(this)) {
            closeEditorForManualSend();
            return;
        }
        finish();
    }

    private void closeEditorForDirectSend() {
        finish();
    }

    private void closeEditorForManualSend() {
        boolean selected = InputMethodSupport.selectThisIme(this);
        Log.i("MahouDebug", "editor-close direct=" + selected);
        if (selected) {
            finish();
            return;
        }
        returning = true;
        InputMethodSupport.showPicker(this);
    }

    private void sendEditedImage() {
        if (isFinishing()) return;
        if (directSend && QqSendAccessibilityService.isAvailable(this)) {
            String problem;
            try {
                RenderParams image = RenderParams.fromState(this, MahouInputMethodService.exportWidth(this));
                problem = QqSendAccessibilityService.sendFromEditor(this, image, originalChat);
            } catch (org.json.JSONException error) {
                problem = "生成图片失败，请重试";
            }
            if (problem == null) closeEditorForDirectSend();
            else showEditorNotice(problem, 4000);
        } else if (MahouInputMethodService.queueCaptionSendAfterEditor()) {
            closeEditorForManualSend();
        } else {
            showEditorNotice("请从 QQ 或 TIM 聊天中使用发到 QQ", 4000);
        }
        if (!isFinishing() && !returning && webView != null) {
            webView.evaluateJavascript("window.resetEditorSend&&window.resetEditorSend();", null);
        }
    }

    private void startVoiceInput() {
        runOnUiThread(() -> {
            if (voicePreparing && voiceInput != null && voiceInput.isPreparing()) {
                voiceInput.cancelPreparation();
                voicePreparing = false;
                updateVoicePreview("", false, false);
                showEditorNotice("已取消语音包准备", 2200);
                return;
            }
            if (voiceListening) {
                if (voiceInput != null) {
                    updateVoicePreview("正在整理识别结果…", true, false);
                    voiceInput.stop();
                    showEditorNotice("正在整理识别结果…", 3500);
                }
                return;
            }
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                updateVoicePreview("", false, false);
                requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQUEST_RECORD_AUDIO);
                return;
            }
            startOfflineSpeechRecognition();
        });
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQUEST_RECORD_AUDIO) return;
        if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            startOfflineSpeechRecognition();
        } else {
            updateVoicePreview("", false, false);
            showEditorNotice("需要麦克风权限才能使用语音输入", 3500);
        }
    }

    private void startOfflineSpeechRecognition() {
        if (voiceInput == null) return;
        if (!voiceInput.hasInstalledModel()) {
            showEditorNotice("首次使用会下载约44MB中文语音包，安装后占用约68MB", 6000);
        }
        voicePreparing = true;
        voiceListening = false;
        updateVoicePreview("正在准备本机语音包…", false, true);
        voiceInput.start(new OfflineSpeechInput.Listener() {
            @Override public void onStatus(String status) {
                voicePreparing = true;
                voiceListening = false;
                updateVoicePreview(status, false, true);
            }

            @Override public void onListening() {
                voicePreparing = false;
                voiceListening = true;
                updateVoicePreview("", true, false);
                showEditorNotice("离线语音已就绪，请说话；再点麦克风结束", 6000);
            }

            @Override public void onPartialText(String text) {
                updateVoicePreview(text, true, false);
            }

            @Override public void onComplete(String text) {
                voicePreparing = false;
                voiceListening = false;
                updateVoicePreview("", false, false);
                if (text == null || text.trim().isEmpty()) {
                    showEditorNotice("没有听清，请再试一次", 3000);
                    return;
                }
                if (webView != null) {
                    webView.evaluateJavascript("window.insertRecognizedText&&window.insertRecognizedText("
                            + JSONObject.quote(text.trim()) + ");", null);
                }
                showEditorNotice("语音已输入", 1800);
            }

            @Override public void onError(String message, Exception error) {
                voicePreparing = false;
                voiceListening = false;
                updateVoicePreview("", false, false);
                Log.w("MahouVoice", message, error);
                showEditorNotice(message, 5000);
            }
        });
    }

    private void showEditorNotice(String message, int durationMs) {
        runOnUiThread(() -> {
            if (webView == null) return;
            webView.evaluateJavascript("window.showAppNotice&&window.showAppNotice(" + JSONObject.quote(message) + "," + durationMs + ");", null);
        });
    }

    private void updateVoicePreview(String text, boolean listening, boolean preparing) {
        runOnUiThread(() -> {
            if (webView == null) return;
            webView.evaluateJavascript("window.setImeVoicePreview&&window.setImeVoicePreview("
                    + JSONObject.quote(text == null ? "" : text) + "," + listening + "," + preparing + ");", null);
        });
    }

    private final class EditorBridge {
        @JavascriptInterface public String dialogLayout(String text, int width, int height, int min, int max) {
            return StickerRenderer.dialogLayout(ImeEditorActivity.this, text, width, height, min, max);
        }

        @JavascriptInterface public String getGeneratorState() { return GeneratorStateStore.read(ImeEditorActivity.this); }
        @JavascriptInterface public String updateGeneratorState(String patch) {
            try { return GeneratorStateStore.update(ImeEditorActivity.this, patch); }
            catch (Exception error) { return "{\"error\":\"无法保存台词\"}"; }
        }
        @JavascriptInterface public String listAssets() {
            try { return AssetStore.displayCatalog(ImeEditorActivity.this).toString(); }
            catch (Exception error) { return "{\"backgrounds\":[],\"characters\":[],\"emotions\":[]}"; }
        }
        @JavascriptInterface public String getAppInfo() {
            try { return AssetStore.getAppInfo(ImeEditorActivity.this); }
            catch (Exception error) { return "{}"; }
        }
        @JavascriptInterface public String getPopupPreference(String key) {
            if (!"uiTheme".equals(key) && !"qqExportSize".equals(key) && !"textKeyboard".equals(key)) return "";
            return getSharedPreferences("mahou_popup_prefs", MODE_PRIVATE).getString(key, "");
        }
        @JavascriptInterface public boolean useBuiltInTextKeyboard() { return builtInKeyboard; }
        @JavascriptInterface public void startVoiceInput() { ImeEditorActivity.this.startVoiceInput(); }
        @JavascriptInterface public void finishImeEditing() { runOnUiThread(ImeEditorActivity.this::closeEditor); }
        @JavascriptInterface public void closeImeEditing() { runOnUiThread(ImeEditorActivity.this::closeEditor); }
        @JavascriptInterface public void sendImeEditingToQQ() { runOnUiThread(ImeEditorActivity.this::sendEditedImage); }
        @JavascriptInterface public void showToast(String text) {}
    }

    static Intent intent(android.content.Context context, boolean directSend, QqSendAccessibilityService.ChatTarget chat) {
        return new Intent(context, ImeEditorActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION)
                .putExtra(EXTRA_DIRECT, directSend).putExtra(EXTRA_CHAT, chat);
    }
}
