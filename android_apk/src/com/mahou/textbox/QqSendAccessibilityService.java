package com.mahou.textbox;

import android.accessibilityservice.AccessibilityService;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.MediaStore.Images.Media;
import android.provider.Settings;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.widget.Toast;
import androidx.core.content.ContextCompat;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

/** The QQ 9.3.90 album flow verified on vivo. A request belongs to one chat and one image. */
public final class QqSendAccessibilityService extends AccessibilityService {
    static final String ACTION_RESULT = "com.mahou.textbox.DIRECT_SEND_RESULT";
    static final String QQ = "com.tencent.mobileqq";
    private static final String ID = QQ + ":id/";
    private static final String STORE = "mahou_send_temporary_media";
    private static final String ALBUM_NAME = "MahouSend";
    private static final String ALBUM_PATH = "Pictures/" + ALBUM_NAME + "/";
    private static final long KEEP_AFTER_SEND_MS = 60_000L;
    private static volatile QqSendAccessibilityService instance;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor();
    private final Runnable advance = this::step;
    private volatile SendSession session;
    private final Runnable warmPreview = () -> {
        if (session == null) worker.execute(this::preparePreview);
    };
    private final BroadcastReceiver changes = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            main.removeCallbacks(warmPreview);
            main.postDelayed(warmPreview, 220L);
        }
    };
    // Only the single worker thread accesses this one-image cache. No draft is published.
    private RenderParams cachedImage;
    private long cachedRevision;
    private ByteArrayOutputStream cachedPng;
    private static final long EDITOR_RETURN_MS = 3000L;

    private enum Stage { RETURN_FROM_EDITOR, PREPARING, OPEN_ALBUM, OPEN_FOLDERS, CHOOSE_FOLDER, SELECT_IMAGE, SEND, RETURN }

    interface SendResult { void finished(String state, String message); }

    private static final class SendSession {
        final long started = SystemClock.elapsedRealtime();
        final String album = ALBUM_NAME;
        final String fileName = "MahouSend-" + UUID.randomUUID().toString().substring(0, 8) + ".png";
        final ChatTarget chat;
        final RenderParams image;
        final SendResult result;
        AccessibilityNodeInfo previousImage;
        Stage stage = Stage.PREPARING;
        volatile Uri media;
        int albumWindow = -1;
        int folderScrolls;
        long nextCheck;
        long scheduledAt;
        long returnedToChatAt;
        boolean sendClicked;

        SendSession(ChatTarget chat, RenderParams image, SendResult result) {
            this.chat = chat;
            this.image = image;
            this.result = result;
        }
    }

    static final class ChatTarget implements android.os.Parcelable {
        final int window;
        final String title;

        private ChatTarget(AccessibilityNodeInfo root) {
            window = root.getWindowId();
            AccessibilityNodeInfo header = view(root, "3xa");
            title = text(header);
        }

        private ChatTarget(android.os.Parcel source) {
            window = source.readInt();
            title = source.readString();
        }

        public static final Creator<ChatTarget> CREATOR = new Creator<>() {
            @Override public ChatTarget createFromParcel(android.os.Parcel source) { return new ChatTarget(source); }
            @Override public ChatTarget[] newArray(int size) { return new ChatTarget[size]; }
        };

        @Override public int describeContents() { return 0; }

        @Override public void writeToParcel(android.os.Parcel destination, int flags) {
            destination.writeInt(window);
            destination.writeString(title);
        }

        boolean matches(AccessibilityNodeInfo root, String currentTitle) {
            return !currentTitle.isEmpty() && root.getWindowId() == window && title.equals(currentTitle);
        }
    }

    static boolean isEnabled(Context context) {
        String enabled = Settings.Secure.getString(context.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (enabled == null) return false;
        ComponentName name = new ComponentName(context, QqSendAccessibilityService.class);
        for (String service : enabled.split(":")) {
            if (name.equals(ComponentName.unflattenFromString(service))) return true;
        }
        return false;
    }

    static String status(Context context) {
        QqSendAccessibilityService service = instance;
        try {
            return new JSONObject().put("enabled", isEnabled(context)).put("connected", service != null)
                    .put("supported", Build.VERSION.SDK_INT >= 29)
                    .put("busy", service != null && service.session != null).toString();
        } catch (org.json.JSONException error) {
            throw new IllegalStateException(error);
        }
    }

    static boolean supportsVersion(Context context) {
        if (Build.VERSION.SDK_INT < 29) return false;
        try {
            PackageInfo qq = context.getPackageManager().getPackageInfo(QQ, 0);
            return "9.3.90".equals(qq.versionName) && qq.getLongVersionCode() == 17090;
        } catch (PackageManager.NameNotFoundException error) {
            return false;
        }
    }

    static boolean isAvailable(Context context) {
        return supportsVersion(context) && isEnabled(context) && instance != null;
    }

    static void openSettings(Activity activity) {
        if (Build.VERSION.SDK_INT < 29) {
            Toast.makeText(activity, "自动发送需要 Android 10 或更新版本", Toast.LENGTH_SHORT).show();
            return;
        }
        new AlertDialog.Builder(activity).setTitle("QQ 辅助发送")
                .setMessage("开启后，每次你点魔裁的“发到 QQ”，它会识别当前聊天与本次临时相册，选中一张刚生成的图片并点 QQ 发送。只支持 QQ 9.3.90，界面内容在本机处理。可随时在系统无障碍设置中关闭。")
                .setNegativeButton("取消", null)
                .setPositiveButton("打开系统设置", (dialog, which) ->
                        activity.startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)))
                .show();
    }

    static void openChat(Context context) {
        Intent launch = context.getPackageManager().getLaunchIntentForPackage(QQ);
        if (launch == null) launch = context.getPackageManager().getLaunchIntentForPackage("com.tencent.tim");
        if (launch == null) {
            Toast.makeText(context, "尚未安装 QQ 或 TIM", Toast.LENGTH_SHORT).show();
            return;
        }
        context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        Toast.makeText(context, "在要发送的聊天里打开魔裁，点发到 QQ", Toast.LENGTH_LONG).show();
    }

    static ChatTarget captureChat() {
        if (instance == null) return null;
        AccessibilityNodeInfo root = instance.foreground();
        return chatTitle(root).isEmpty() ? null : new ChatTarget(root);
    }

    static String begin(MahouInputMethodService ime, RenderParams image) {
        return begin(ime, image, null, ime::onDirectSendFinished);
    }

    static String sendFromEditor(ImeEditorActivity editor, RenderParams image, ChatTarget originalChat) {
        if (originalChat == null) return "无法确认原聊天，请回到 QQ 再发图";
        if (!supportsVersion(editor)) return "自动发送试用版适用于 QQ 9.3.90";
        Context app = editor.getApplicationContext();
        return begin(editor, image, originalChat, (state, message) -> {
            if (!InputMethodSupport.isSelected(app) && !InputMethodSupport.selectThisIme(app)) {
                ImeReturnChip.show(app);
                if (androidx.core.app.NotificationManagerCompat.from(app).areNotificationsEnabled()) {
                    ImeReturnNotifier.show(app);
                }
            }
            Toast.makeText(app, message,
                    "submitted".equals(state) ? Toast.LENGTH_SHORT : Toast.LENGTH_LONG).show();
        });
    }

    private static String begin(Context context, RenderParams image, ChatTarget expectedChat,
                                SendResult result) {
        QqSendAccessibilityService service = instance;
        if (service == null) {
            return isEnabled(context) ? "QQ 辅助发送正在连接，请稍后重试" : "请先在魔裁设置中开启 QQ 辅助发送";
        }
        return service.start(image, expectedChat, result);
    }

    static void cancel() {
        QqSendAccessibilityService service = instance;
        if (service != null && service.session != null && !service.session.sendClicked) {
            service.finish("cancelled", "发送已停止");
        }
    }

    @Override protected void onServiceConnected() {
        if (instance == this) return;
        instance = this;
        IntentFilter filter = new IntentFilter(GeneratorStateStore.ACTION_STATE_CHANGED);
        filter.addAction(AssetStore.ACTION_ASSETS_CHANGED);
        ContextCompat.registerReceiver(this, changes, filter, ContextCompat.RECEIVER_NOT_EXPORTED);
        main.postDelayed(warmPreview, 350L);
        for (var entry : getSharedPreferences(STORE, MODE_PRIVATE).getAll().entrySet()) {
            Uri uri = Uri.parse(entry.getKey());
            long created = entry.getValue() instanceof Long ? (Long) entry.getValue() : 0L;
            removeLater(uri, Math.max(0, KEEP_AFTER_SEND_MS - (System.currentTimeMillis() - created)));
        }
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) {
        SendSession current = session;
        if (current != null && current.stage != Stage.PREPARING) scheduleCheck(current, 0L);
    }

    @Override public void onInterrupt() { cancel(); }

    @Override public void onDestroy() {
        if (session != null) finish("cancelled", session.sendClicked ? "已点 QQ 发送，请查看当前聊天" : "QQ 辅助发送已关闭");
        if (instance == this) {
            instance = null;
            unregisterReceiver(changes);
        }
        main.removeCallbacks(warmPreview);
        main.removeCallbacks(advance);
        worker.shutdown();
        super.onDestroy();
    }

    private String start(RenderParams image, ChatTarget expectedChat, SendResult result) {
        if (session != null) return "上一张图片正在发送，请稍候";
        AccessibilityNodeInfo chat = foreground();
        boolean fromEditor = expectedChat != null;
        if (fromEditor) {
            if (chat == null || !getPackageName().contentEquals(chat.getPackageName())) return "请在台词编辑页发送";
        } else if (chatTitle(chat).isEmpty()) return "请打开要发图的 QQ 聊天";
        SendSession pending = new SendSession(fromEditor ? expectedChat : new ChatTarget(chat), image, result);
        main.removeCallbacks(warmPreview);
        session = pending;
        if (fromEditor) {
            pending.stage = Stage.RETURN_FROM_EDITOR;
            // Encode in memory while QQ resumes. Publishing still requires the original chat.
            worker.execute(() -> {
                if (session == pending) warmImage(pending.image);
            });
        } else prepareInChat(pending, chat);
        scheduleCheck(pending, 32L);
        return null;
    }

    private void prepareInChat(SendSession current, AccessibilityNodeInfo chat) {
        current.previousImage = latestOutgoingImage(chat);
        current.stage = Stage.PREPARING;
        worker.execute(() -> prepare(current));
    }

    private void preparePreview() {
        if (session != null || !supportsVersion(this)) return;
        try {
            RenderParams image = RenderParams.fromState(this, MahouInputMethodService.exportWidth(this));
            if (!image.emotion.isEmpty() && !image.characterKey.isEmpty()) warmImage(image);
        } catch (JSONException ignored) {
            // The first generator state may not have been saved yet.
        }
    }

    private void warmImage(RenderParams image) {
        try {
            pngFor(image);
        } catch (IOException | JSONException | RuntimeException | OutOfMemoryError error) {
            // An explicit send retries rendering and reports errors through the normal path.
            cachedPng = null;
        }
    }

    private ByteArrayOutputStream pngFor(RenderParams image) throws IOException, JSONException {
        long revision = AssetStore.catalogRevision();
        if (cachedPng != null && cachedRevision == revision && image.sameImage(cachedImage)) return cachedPng;
        cachedPng = null;
        Bitmap bitmap = StickerRenderer.render(getApplicationContext(), image);
        try {
            ByteArrayOutputStream png = new ByteArrayOutputStream(256 * 1024);
            if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, png)) throw new IOException("encode");
            cachedRevision = revision;
            cachedImage = image;
            cachedPng = png;
            return png;
        } finally {
            bitmap.recycle();
        }
    }

    private void prepare(SendSession pending) {
        Uri uri = null;
        try {
            if (session != pending) return;
            ByteArrayOutputStream png = pngFor(pending.image);
            if (session != pending) return;
            // The journal only contains our own temporary images, never other gallery items.
            for (String previous : getSharedPreferences(STORE, MODE_PRIVATE).getAll().keySet()) {
                removeMedia(Uri.parse(previous));
            }
            ContentValues values = new ContentValues();
            values.put(Media.DISPLAY_NAME, pending.fileName);
            values.put(Media.MIME_TYPE, "image/png");
            values.put(Media.RELATIVE_PATH, ALBUM_PATH);
            values.put(Media.DATE_TAKEN, System.currentTimeMillis());
            values.put(Media.IS_PENDING, 1);
            uri = getContentResolver().insert(Media.EXTERNAL_CONTENT_URI, values);
            if (uri == null) throw new IOException("insert");
            if (!getSharedPreferences(STORE, MODE_PRIVATE).edit().putLong(uri.toString(), System.currentTimeMillis()).commit()) {
                throw new IOException("record");
            }
            try (OutputStream output = getContentResolver().openOutputStream(uri)) {
                if (output == null) throw new IOException("write");
                png.writeTo(output);
            }
            if (session != pending) return;
            values.clear();
            values.put(Media.IS_PENDING, 0);
            if (getContentResolver().update(uri, values, null, null) != 1) throw new IOException("publish");
            pending.media = uri;
            if (session != pending) return;
            uri = null;
            main.post(() -> {
                if (session != pending) return;
                mark(pending, "image_ready");
                pending.stage = Stage.OPEN_ALBUM;
                step();
            });
        } catch (Exception | OutOfMemoryError error) {
            main.post(() -> {
                if (session == pending) finish("error", "未能生成发送图片，请重试");
            });
        } finally {
            if (uri != null) removeMedia(uri);
        }
    }

    // QQ events can bring a pending poll forward, but cannot queue duplicate taps.
    private void scheduleCheck(SendSession current, long delay) {
        long at = Math.max(current.nextCheck, SystemClock.uptimeMillis() + delay);
        if (current.scheduledAt != 0 && current.scheduledAt <= at) return;
        main.removeCallbacks(advance);
        current.scheduledAt = at;
        main.postAtTime(advance, at);
    }

    private void step() {
        main.removeCallbacks(advance);
        SendSession current = session;
        if (current == null) return;
        current.scheduledAt = 0;
        if (SystemClock.elapsedRealtime() - current.started >= 10_000L) {
            finish("error", current.sendClicked ? "已点 QQ 发送，请在当前聊天核对图片" : "没有找到本次图片，发送已停止");
            return;
        }
        Stage previous = current.stage;
        current.nextCheck = SystemClock.uptimeMillis() + 24L;
        try {
            advance(current);
        } catch (RuntimeException error) {
            finish("error", current.sendClicked ? "已点 QQ 发送，请查看当前聊天" : "QQ 界面已变化，发送已停止");
        }
        if (session == current) scheduleCheck(current, current.stage == previous ? 68L : 32L);
    }

    private void advance(SendSession current) {
        AccessibilityNodeInfo root = foreground();
        String header = chatTitle(root);
        boolean originalChat = current.chat.matches(root, header);
        if (current.stage == Stage.RETURN_FROM_EDITOR) {
            if (originalChat) prepareInChat(current, root);
            else if (SystemClock.elapsedRealtime() - current.started > EDITOR_RETURN_MS
                    || !header.isEmpty() || (root != null && !getPackageName().contentEquals(root.getPackageName())
                    && !QQ.contentEquals(root.getPackageName()))) {
                finish("cancelled", "未能返回原聊天，图片未发送");
            }
            return;
        }
        if (root == null) return;
        if (!QQ.contentEquals(root.getPackageName())) {
            mark(current, "left_qq_" + root.getPackageName());
            finish("cancelled", "已离开原聊天，发送已停止");
            return;
        }
        if (header.isEmpty() && isRecipientPicker(root)) {
            finish("cancelled", "出现了选择会话页面，发送已停止");
            return;
        }
        if (!header.isEmpty() && !originalChat) {
            mark(current, "chat_changed_window=" + root.getWindowId());
            finish("cancelled", "聊天已切换，发送已停止");
            return;
        }
        // QQ can temporarily omit the editor while it lays out the resized chat.
        if (current.stage == Stage.PREPARING) return;
        if (current.stage == Stage.OPEN_ALBUM) {
            if (!originalChat) {
                if (root.getWindowId() != current.chat.window) finish("cancelled", "已离开原聊天，发送已停止");
            } else {
                // QQ may already expose the toolbar while the IME is still animating.
                AccessibilityNodeInfo album = albumButton(root);
                if (album != null && click(album)) move(current, Stage.OPEN_FOLDERS);
            }
            return;
        }
        if (current.stage == Stage.RETURN) {
            if (originalChat) {
                if (current.returnedToChatAt == 0L) current.returnedToChatAt = SystemClock.elapsedRealtime();
                AccessibilityNodeInfo latest = latestOutgoingImage(root);
                boolean imageBubbleAppeared = latest != null && !latest.equals(current.previousImage);
                boolean fileCardAppeared = !imageBubbleAppeared && hasVisibleText(root, current.fileName);
                boolean settledInChat = SystemClock.elapsedRealtime() - current.returnedToChatAt >= 1800L;
                if (imageBubbleAppeared || fileCardAppeared || settledInChat) {
                    mark(current, imageBubbleAppeared ? "image_in_chat" : (fileCardAppeared ? "file_in_chat" : "chat_settled"));
                    finish("submitted", "已发到当前聊天");
                }
            }
            return;
        }
        if (originalChat) {
            if (current.albumWindow != -1) finish("cancelled", "已退出 QQ 相册，发送已停止");
            return;
        }
        AccessibilityNodeInfo title = view(root, "xsd");
        AccessibilityNodeInfo send = view(root, "xs7");
        if (current.albumWindow != -1 && root.getWindowId() != current.albumWindow) {
            finish("cancelled", "QQ 相册已切换，发送已停止");
            return;
        }
        // Content-change events can arrive between removing the old album view and binding the next.
        if (root.getWindowId() == current.chat.window || title == null || send == null) return;
        if (current.albumWindow == -1) current.albumWindow = root.getWindowId();
        switch (current.stage) {
            case OPEN_FOLDERS:
                AccessibilityNodeInfo dropdown = view(root, "xs8");
                if (description(dropdown).endsWith("已收起") && click(dropdown)) move(current, Stage.CHOOSE_FOLDER);
                break;
            case CHOOSE_FOLDER:
                chooseFolder(current, root);
                break;
            case SELECT_IMAGE:
                if (!current.album.equals(text(title)) || send.isEnabled()) return;
                AccessibilityNodeInfo checkbox = photoCheckbox(root);
                if (checkbox != null && !checkbox.isChecked() && click(checkbox.getParent())) move(current, Stage.SEND);
                break;
            case SEND:
                if (!current.album.equals(text(title)) || !text(send).matches("发送\\s*[（(]\\s*1\\s*[)）]")) return;
                AccessibilityNodeInfo checked = photoCheckbox(root);
                if (checked == null || !checked.isChecked()) return;
                move(current, Stage.RETURN);
                current.sendClicked = click(send);
                if (current.sendClicked) mark(current, "qq_send_clicked");
                else finish("error", "QQ 的发送按钮未响应");
                break;
            default:
                break;
        }
    }

    private void chooseFolder(SendSession current, AccessibilityNodeInfo root) {
        if (!description(view(root, "xs8")).endsWith("已展开")) return;
        AccessibilityNodeInfo folder = firstView(root, "album_item_title", node -> current.album.equals(text(node)));
        if (folder == null) {
            if (current.folderScrolls < 3) {
                AccessibilityNodeInfo scroll = unique(root, AccessibilityNodeInfo::isScrollable);
                if (scroll != null && scroll.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) {
                    current.folderScrolls++;
                    current.nextCheck = SystemClock.uptimeMillis() + 150L;
                }
            }
            return;
        }
        AccessibilityNodeInfo row = folder.getParent();
        if (row == null || !text(view(row, "mmy")).matches("[（(]\\s*1\\s*[)）]")) {
            finish("error", "临时相册中的图片数量不正确，发送已停止");
            return;
        }
        for (int depth = 0; row != null && !row.isClickable() && depth < 3; depth++) row = row.getParent();
        if (click(row)) move(current, Stage.SELECT_IMAGE);
    }

    private AccessibilityNodeInfo foreground() {
        for (AccessibilityWindowInfo window : getWindows()) {
            if (window.getType() == AccessibilityWindowInfo.TYPE_APPLICATION) return window.getRoot();
        }
        return getRootInActiveWindow();
    }

    private static String chatTitle(AccessibilityNodeInfo root) {
        if (root == null || !QQ.contentEquals(root.getPackageName())) return "";
        AccessibilityNodeInfo input = view(root, "input");
        return input != null && input.isEditable() && !input.isPassword() ? text(view(root, "3xa")) : "";
    }

    private static AccessibilityNodeInfo albumButton(AccessibilityNodeInfo root) {
        AccessibilityNodeInfo button = null;
        for (AccessibilityNodeInfo node : root.findAccessibilityNodeInfosByText("相册")) {
            if (!node.isVisibleToUser() || !node.isClickable() || !"相册".equals(description(node))) continue;
            if (button != null) return null;
            button = node;
        }
        return button != null ? button : unique(root, node -> node.isClickable() && "相册".equals(description(node)));
    }

    private static AccessibilityNodeInfo photoCheckbox(AccessibilityNodeInfo root) {
        AccessibilityNodeInfo photo = null;
        for (AccessibilityNodeInfo node : root.findAccessibilityNodeInfosByViewId(ID + "xro")) {
            if (!node.isVisibleToUser()) continue;
            if (photo != null || !description(node).startsWith("照片")) return null;
            photo = node;
        }
        return unique(photo, AccessibilityNodeInfo::isCheckable);
    }

    private static AccessibilityNodeInfo latestOutgoingImage(AccessibilityNodeInfo root) {
        Rect window = new Rect();
        root.getBoundsInScreen(window);
        Rect bounds = new Rect();
        AccessibilityNodeInfo latest = null;
        int bottom = 0;
        for (AccessibilityNodeInfo image : root.findAccessibilityNodeInfosByViewId(ID + "mku")) {
            image.getBoundsInScreen(bounds);
            if (image.isVisibleToUser() && "图片".equals(description(image))
                    && bounds.right > window.right - window.width() / 5 && bounds.bottom > bottom) {
                latest = image;
                bottom = bounds.bottom;
            }
        }
        return latest;
    }

    private static boolean hasVisibleText(AccessibilityNodeInfo root, String query) {
        for (AccessibilityNodeInfo node : root.findAccessibilityNodeInfosByText(query)) {
            if (node.isVisibleToUser() && text(node).contains(query)) return true;
        }
        return false;
    }

    private static boolean isRecipientPicker(AccessibilityNodeInfo root) {
        for (AccessibilityNodeInfo node : root.findAccessibilityNodeInfosByText("选择")) {
            if (!node.isVisibleToUser()) continue;
            switch (text(node)) {
                case "选择联系人": case "选择好友": case "选择会话": case "选择群聊": return true;
            }
        }
        for (AccessibilityNodeInfo node : root.findAccessibilityNodeInfosByText("发送给")) {
            if (node.isVisibleToUser() && "发送给".equals(text(node))) return true;
        }
        return false;
    }

    private static AccessibilityNodeInfo view(AccessibilityNodeInfo root, String id) {
        return firstView(root, id, node -> true);
    }

    private static AccessibilityNodeInfo firstView(AccessibilityNodeInfo root, String id, Predicate<AccessibilityNodeInfo> filter) {
        for (AccessibilityNodeInfo node : root.findAccessibilityNodeInfosByViewId(ID + id)) {
            if (node.isVisibleToUser() && filter.test(node)) return node;
        }
        return null;
    }

    private static AccessibilityNodeInfo unique(AccessibilityNodeInfo root, Predicate<AccessibilityNodeInfo> match) {
        List<AccessibilityNodeInfo> nodes = find(root, match, 2);
        return nodes.size() == 1 ? nodes.get(0) : null;
    }

    private static List<AccessibilityNodeInfo> find(AccessibilityNodeInfo root, Predicate<AccessibilityNodeInfo> match, int limit) {
        List<AccessibilityNodeInfo> found = new java.util.ArrayList<>(limit);
        collect(root, match, limit, found, 0);
        return found;
    }

    private static void collect(AccessibilityNodeInfo node, Predicate<AccessibilityNodeInfo> match, int limit,
                                List<AccessibilityNodeInfo> found, int depth) {
        if (node == null || !node.isVisibleToUser() || depth > 36 || found.size() >= limit) return;
        if (match.test(node)) found.add(node);
        for (int i = 0; i < node.getChildCount() && found.size() < limit; i++) collect(node.getChild(i), match, limit, found, depth + 1);
    }

    private static String text(AccessibilityNodeInfo node) { return node == null || node.getText() == null ? "" : node.getText().toString(); }
    private static String description(AccessibilityNodeInfo node) { return node == null || node.getContentDescription() == null ? "" : node.getContentDescription().toString(); }

    private static boolean click(AccessibilityNodeInfo node) {
        return node != null && node.isVisibleToUser() && node.isEnabled() && node.isClickable()
                && QQ.contentEquals(node.getPackageName()) && node.performAction(AccessibilityNodeInfo.ACTION_CLICK);
    }

    private static void move(SendSession current, Stage stage) {
        current.stage = stage;
        current.nextCheck = SystemClock.uptimeMillis() + 32L;
        if (stage != Stage.RETURN) mark(current, "stage_" + stage.name());
    }

    private void finish(String state, String message) {
        SendSession current = session;
        session = null;
        main.removeCallbacks(advance);
        mark(current, state);
        if (current.sendClicked && !"submitted".equals(state)) {
            current.result.finished("check", "已点 QQ 发送，请在当前聊天核对图片");
        } else current.result.finished(state, message);
        if (current.media != null) removeLater(current.media, current.sendClicked ? KEEP_AFTER_SEND_MS : 0L);
    }

    private static void mark(SendSession current, String step) {
        if (BuildConfig.DEBUG) Log.i("MahouQqSend", step + " elapsed_ms=" + (SystemClock.elapsedRealtime() - current.started));
    }

    private void removeLater(Uri uri, long delay) {
        worker.schedule(() -> {
            if (getSharedPreferences(STORE, MODE_PRIVATE).contains(uri.toString())) removeMedia(uri);
        }, delay, TimeUnit.MILLISECONDS);
    }

    private void removeMedia(Uri uri) {
        if (!"content".equals(uri.getScheme()) || !"media".equals(uri.getAuthority())) return;
        try {
            getContentResolver().delete(uri, null, null);
        } catch (SecurityException error) {
            // A MediaStore row can disappear before its scheduled cleanup runs.
            try (Cursor row = getContentResolver().query(uri, new String[]{Media._ID}, null, null, null)) {
                if (row == null || row.moveToFirst()) return;
            } catch (RuntimeException queryError) {
                Log.w("MahouQqSend", "Could not check the temporary image", queryError);
                return;
            }
        } catch (RuntimeException error) {
            Log.w("MahouQqSend", "Temporary image cleanup will be retried", error);
            return;
        }
        getSharedPreferences(STORE, MODE_PRIVATE).edit().remove(uri.toString()).apply();
    }
}
