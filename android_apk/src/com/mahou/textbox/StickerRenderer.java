package com.mahou.textbox;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Native port of the mobile.js export canvas: background, role, dialogue text and role name. */
final class StickerRenderer {
    private static final int CANVAS_WIDTH = 2560;
    private static final int CANVAS_HEIGHT = 834;
    private static final int ROLE_TOP = 134;
    private static final int TEXT_LEFT = 728;
    private static final int TEXT_TOP = 355;
    private static final int TEXT_RIGHT = 2339;
    private static final int TEXT_BOTTOM = 800;
    private static final int MIN_FONT_SIZE = 12;
    private static final int MAX_FONT_SIZE = 145;
    private static final int BUILT_IN_BACKGROUND_COUNT = 16;
    private static final int BASE_COLOR = 0xFF111218;
    private static final int WHITE = 0xFFFFFFFF;
    private static final int BRACKET_COLOR = 0xFF89B1FB;
    private static final int TEXT_SHADOW = 0xD1000000;
    private static final int FLAGS = Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG
            | Paint.LINEAR_TEXT_FLAG | Paint.FILTER_BITMAP_FLAG;

    private static final class NamePart {
        final String text;
        final int x;
        final int y;
        final int size;
        final int color;

        NamePart(String text, int x, int y, int size, int color) {
            this.text = text;
            this.x = x;
            this.y = y;
            this.size = size;
            this.color = color;
        }
    }

    private static final class Role {
        final String key;
        final int emotions;
        final int color;
        final NamePart[] nameParts;

        Role(String key, int emotions, int color, NamePart... nameParts) {
            this.key = key;
            this.emotions = emotions;
            this.color = color;
            this.nameParts = nameParts;
        }
    }

    // Same order as the character table in mobile.js; index 2 (sherri) is the fallback role.
    private static final Role[] ROLES = {
            new Role("ema", 8, 0xFFFD91AF,
                    new NamePart("樱", 759, 73, 186, 0xFFFD91AF),
                    new NamePart("羽", 949, 175, 92, WHITE),
                    new NamePart("艾", 1039, 117, 147, WHITE),
                    new NamePart("玛", 1183, 175, 92, WHITE)),
            new Role("hiro", 6, 0xFFEF4F54,
                    new NamePart("二", 759, 63, 196, 0xFFEF4F54),
                    new NamePart("阶堂", 955, 175, 92, WHITE),
                    new NamePart("希", 1143, 110, 147, WHITE),
                    new NamePart("罗", 1283, 175, 92, WHITE)),
            new Role("sherri", 7, 0xFF89B1FB,
                    new NamePart("橘", 759, 73, 186, 0xFF89B1FB),
                    new NamePart("雪", 943, 110, 147, WHITE),
                    new NamePart("莉", 1093, 175, 92, WHITE)),
            new Role("hanna", 5, 0xFFA9C71E,
                    new NamePart("远", 759, 73, 186, 0xFFA9C71E),
                    new NamePart("野", 945, 175, 92, WHITE),
                    new NamePart("汉", 1042, 117, 147, WHITE),
                    new NamePart("娜", 1186, 175, 92, WHITE)),
            new Role("anan", 9, 0xFF9F91FB,
                    new NamePart("夏", 759, 73, 186, 0xFF9F91FB),
                    new NamePart("目", 949, 175, 92, WHITE),
                    new NamePart("安", 1039, 117, 147, WHITE),
                    new NamePart("安", 1183, 175, 92, WHITE)),
            new Role("yuki", 18, 0xFFC3D1E7,
                    new NamePart("月", 759, 63, 196, 0xFFC3D1E7),
                    new NamePart("代", 948, 175, 92, WHITE),
                    new NamePart("雪", 1053, 117, 147, WHITE)),
            new Role("meruru", 6, 0xFFE3B9AF,
                    new NamePart("冰", 759, 73, 186, 0xFFE3B9AF),
                    new NamePart("上", 945, 175, 92, WHITE),
                    new NamePart("梅", 1042, 117, 147, WHITE),
                    new NamePart("露露", 1186, 175, 92, WHITE)),
            new Role("noa", 6, 0xFF68DFE7,
                    new NamePart("城", 759, 73, 186, 0xFF68DFE7),
                    new NamePart("崎", 945, 175, 92, WHITE),
                    new NamePart("诺", 1042, 117, 147, WHITE),
                    new NamePart("亚", 1186, 175, 92, WHITE)),
            new Role("reia", 7, 0xFFFDB158,
                    new NamePart("莲", 759, 73, 186, 0xFFFDB158),
                    new NamePart("见", 945, 175, 92, WHITE),
                    new NamePart("蕾", 1042, 117, 147, WHITE),
                    new NamePart("雅", 1186, 175, 92, WHITE)),
            new Role("miria", 4, 0xFFEBCF8B,
                    new NamePart("佐", 759, 73, 186, 0xFFEBCF8B),
                    new NamePart("伯", 945, 175, 92, WHITE),
                    new NamePart("米", 1042, 117, 147, WHITE),
                    new NamePart("莉亚", 1186, 175, 92, WHITE)),
            new Role("nanoka", 5, 0xFF838F93,
                    new NamePart("黑", 759, 63, 196, 0xFF838F93),
                    new NamePart("部", 955, 175, 92, WHITE),
                    new NamePart("奈", 1053, 117, 147, WHITE),
                    new NamePart("叶香", 1197, 175, 92, WHITE)),
            new Role("mago", 5, 0xFFB97CEB,
                    new NamePart("宝", 759, 73, 186, 0xFFB97CEB),
                    new NamePart("生", 945, 175, 92, WHITE),
                    new NamePart("玛", 1042, 117, 147, WHITE),
                    new NamePart("格", 1186, 175, 92, WHITE)),
            new Role("alisa", 6, 0xFFEB4B3C,
                    new NamePart("紫", 759, 73, 186, 0xFFEB4B3C),
                    new NamePart("藤", 945, 175, 92, WHITE),
                    new NamePart("亚", 1042, 117, 147, WHITE),
                    new NamePart("里沙", 1186, 175, 92, WHITE)),
            new Role("coco", 5, 0xFFFB724E,
                    new NamePart("泽", 759, 73, 186, 0xFFFB724E),
                    new NamePart("渡", 945, 175, 92, WHITE),
                    new NamePart("可", 1042, 117, 147, WHITE),
                    new NamePart("可", 1186, 175, 92, WHITE))
    };

    private static final Paint textPaint = new Paint(FLAGS);
    private static final Paint bitmapPaint = new Paint(FLAGS);
    private static final Paint pixelPaint = new Paint();
    private static final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    // mobile.js draws with textBaseline "top"; on this font the baseline is 0.8 em below that top (measured on device).
    private static final float TOP_TO_BASELINE = 0.8f;
    private static Typeface typeface;
    // The key carries the sha256 of every custom asset in use, so an edited asset never hits a stale composite.
    private static String cacheKey = "";
    private static Bitmap cache;

    private StickerRenderer() {}

    private static void ensureFont(Context context) {
        if (typeface == null) {
            typeface = Typeface.createFromAsset(context.getAssets(), "font3.ttf");
            textPaint.setTypeface(typeface);
        }
    }

    /** Draws one image at params.width. The caller owns and must recycle the returned bitmap. */
    static synchronized Bitmap render(Context context, RenderParams params) throws IOException, JSONException {
        ensureFont(context);
        String gameKey = params.gameKey == null || params.gameKey.isEmpty() ? "mahou" : params.gameKey;
        String backgroundKey = normalizeBackgroundKey(params.backgroundKey);
        String backgroundPath = builtInBackgroundPath(backgroundKey);
        Role role = findRole(params.characterKey);
        boolean needManifest = backgroundPath == null || role == null || !"mahou".equals(gameKey);
        JSONObject manifest = needManifest ? AssetStore.displayCatalog(context) : null;

        JSONObject theme = null;
        String version = needManifest ? Long.toString(AssetStore.catalogRevision()) : "";
        if (!"mahou".equals(gameKey) && manifest != null) {
            JSONArray themes = manifest.optJSONArray("themes");
            if (themes != null) {
                theme = findItem(themes, gameKey);
            }
            if (theme == null) {
                gameKey = "mahou";
            } else {
                version += "|t:" + theme.optString("sha256", "") + ":" + theme.optString("frameMode", "")
                        + ":" + theme.optInt("canvasWidth", CANVAS_WIDTH) + "x" + theme.optInt("canvasHeight", CANVAS_HEIGHT);
            }
        }

        if (backgroundPath == null) {
            JSONObject item = findItem(manifest.getJSONArray("backgrounds"), backgroundKey);
            if (item == null) {
                backgroundKey = "builtin-1";
                backgroundPath = builtInBackgroundPath(backgroundKey);
            } else {
                backgroundPath = item.getString("path");
                version += item.getString("sha256");
            }
        }
        JSONObject custom = null;
        if (role == null) {
            custom = findItem(manifest.getJSONArray("characters"), params.characterKey);
            if (custom == null) role = ROLES[2];
        }
        int emotion = Integer.parseInt(params.emotion);
        String characterKey;
        String rolePath;
        if (role != null) {
            emotion = Math.min(emotion, role.emotions);
            characterKey = role.key;
            rolePath = role.key + "/" + role.key + " (" + emotion + ").png";
        } else {
            List<JSONObject> emotions = ownerEmotions(manifest.getJSONArray("emotions"), custom.getString("id"));
            emotion = Math.min(emotion, Math.max(1, emotions.size()));
            characterKey = custom.getString("id");
            JSONObject image = emotions.isEmpty() ? custom : emotions.get(emotion - 1);
            rolePath = image.getString("path");
            version += custom.getString("sha256") + image.getString("sha256") + custom.getJSONObject("fit")
                    + custom.optString("label", "");
        }

        int cw = theme == null ? CANVAS_WIDTH : theme.optInt("canvasWidth", CANVAS_WIDTH);
        int ch = theme == null ? CANVAS_HEIGHT : theme.optInt("canvasHeight", CANVAS_HEIGHT);
        int width = params.width;
        int height = Math.max(1, (int) Math.round((double) ch * width / cw));
        String key = gameKey + "|" + backgroundKey + "|" + characterKey + "|" + emotion + "|" + width + "|" + version;
        if (!key.equals(cacheKey)) {
            Bitmap composite = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(composite);
            canvas.scale((float) width / cw, (float) width / cw);
            canvas.drawColor(BASE_COLOR);

            Bitmap backgroundImage = decode(context, backgroundPath);
            if (theme == null || "baked".equals(theme.optString("frameMode", "baked"))) {
                drawImage(canvas, backgroundImage, 0, 0, cw, ch);
            } else {
                drawImageCover(canvas, backgroundImage, 0, 0, cw, ch);
            }
            backgroundImage.recycle();

            Bitmap roleImage = decode(context, rolePath);
            Bitmap themeSkin = null;
            if (theme != null && !"baked".equals(theme.optString("frameMode", "baked"))) {
                String skinPath = theme.optString("path", "");
                if (!skinPath.isEmpty()) themeSkin = decode(context, skinPath);
            }

            boolean behindFrame = theme != null && "behind_frame".equals(theme.optString("roleLayer", "above_frame"));
            if (behindFrame) drawRoleForTheme(canvas, roleImage, custom, theme);
            if (theme != null) drawFrameForTheme(canvas, themeSkin, theme);
            if (!behindFrame) drawRoleForTheme(canvas, roleImage, custom, theme);
            if (theme != null && !"blocks".equals(theme.optString("nameStyle", "blocks"))) {
                drawThemedName(canvas, themeSkin, theme, role, custom);
            }

            roleImage.recycle();
            if (themeSkin != null) themeSkin.recycle();
            if (cache != null) cache.recycle();
            cache = composite;
            cacheKey = key;
        }

        Bitmap output = cache.copy(Bitmap.Config.ARGB_8888, true);
        Canvas canvas = new Canvas(output);
        canvas.scale((float) width / cw, (float) width / cw);

        if (theme == null) {
            drawDialogText(canvas, params.text, TEXT_LEFT, TEXT_TOP, TEXT_RIGHT, TEXT_BOTTOM,
                    MIN_FONT_SIZE, MAX_FONT_SIZE, WHITE,
                    role != null && "anan".equals(role.key) ? role.color : BRACKET_COLOR);
            drawMahouName(canvas, role, custom);
        } else {
            JSONObject tr = theme.optJSONObject("textRect");
            int tx = tr != null ? (int) Math.round(tr.optDouble("x", 248)) : 248;
            int ty = tr != null ? (int) Math.round(tr.optDouble("y", ch - 192)) : ch - 192;
            int tw = tr != null ? (int) Math.round(tr.optDouble("w", cw - 280)) : cw - 280;
            int th = tr != null ? (int) Math.round(tr.optDouble("h", 164)) : 164;
            int minFont = (int) Math.round(theme.optDouble("minFontSize", 16));
            int maxFont = (int) Math.round(theme.optDouble("maxFontSize", 48));
            int baseColor = parseHexColor(theme.optString("textColor", "#ffffff"), WHITE);
            int brColor = parseHexColor(theme.optString("bracketColor", "#89b1fb"), BRACKET_COLOR);
            drawDialogText(canvas, params.text, tx, ty, tx + tw, ty + th, minFont, maxFont, baseColor, brColor);
            if ("blocks".equals(theme.optString("nameStyle", "blocks"))) {
                drawMahouName(canvas, role, custom);
            }
        }
        return output;
    }

    private static void drawMahouName(Canvas canvas, Role role, JSONObject custom) throws JSONException {
        if (role != null) {
            for (NamePart part : role.nameParts) {
                drawName(canvas, part.text, part.x, part.y, part.size, part.color, 2);
            }
        } else {
            JSONArray blocks = custom.getJSONArray("nameBlocks");
            for (int i = 0; i < blocks.length(); i++) {
                JSONObject block = blocks.getJSONObject(i);
                drawName(canvas, block.getString("text"), block.getDouble("x"), block.getDouble("y"),
                        block.getDouble("size"), Color.parseColor(block.getString("color")), 3);
            }
        }
    }

    private static void drawRoleForTheme(Canvas canvas, Bitmap roleImage, JSONObject custom, JSONObject theme)
            throws JSONException {
        if (theme == null) {
            if (custom == null) {
                drawImage(canvas, roleImage, 0, ROLE_TOP, roleImage.getWidth(), roleImage.getHeight());
            } else {
                JSONObject fit = custom.getJSONObject("fit");
                drawImage(canvas, roleImage, fit.getDouble("x"), fit.getDouble("y"),
                        fit.getDouble("w"), fit.getDouble("h"));
            }
            return;
        }
        JSONObject rr = theme.optJSONObject("roleRect");
        double rx = rr != null ? rr.optDouble("x", 24) : 24;
        double ry = rr != null ? rr.optDouble("y", 744) : 744;
        double rw = rr != null ? rr.optDouble("w", 192) : 192;
        double rh = rr != null ? rr.optDouble("h", 192) : 192;
        String fitMode = theme.optString("roleFit", "contain");
        if ("cover".equals(fitMode)) {
            drawImageCover(canvas, roleImage, rx, ry, rw, rh);
        } else if ("stretch".equals(fitMode)) {
            drawImage(canvas, roleImage, rx, ry, rw, rh);
        } else {
            double scale = Math.min(rw / Math.max(1, roleImage.getWidth()), rh / Math.max(1, roleImage.getHeight()));
            double dw = roleImage.getWidth() * scale;
            double dh = roleImage.getHeight() * scale;
            drawImage(canvas, roleImage, rx + (rw - dw) / 2.0, ry + (rh - dh) / 2.0, dw, dh);
        }
    }

    private static void drawFrameForTheme(Canvas canvas, Bitmap skin, JSONObject theme) {
        String mode = theme.optString("frameMode", "baked");
        if ("baked".equals(mode) || skin == null) return;
        JSONObject fr = theme.optJSONObject("frameRect");
        int cw = theme.optInt("canvasWidth", CANVAS_WIDTH);
        int ch = theme.optInt("canvasHeight", CANVAS_HEIGHT);
        double fx = fr != null ? fr.optDouble("x", 0) : 0;
        double fy = fr != null ? fr.optDouble("y", ch - 240) : ch - 240;
        double fw = fr != null ? fr.optDouble("w", cw) : cw;
        double fh = fr != null ? fr.optDouble("h", 240) : 240;
        if ("overlay".equals(mode)) {
            drawImage(canvas, skin, fx, fy, fw, fh);
        } else if ("rmvxa_windowskin".equals(mode)) {
            int scale = Math.max(1, (int) Math.round(theme.optDouble("windowScale", 2)));
            float backOpacity = (float) theme.optDouble("backOpacity", 0.84);
            float tileOpacity = (float) theme.optDouble("tileOpacity", 0.22);
            boolean showArrow = theme.optBoolean("showPauseArrow", true);
            drawRmvxaWindow(canvas, skin, (float) fx, (float) fy, (float) fw, (float) fh,
                    scale, backOpacity, tileOpacity, showArrow);
        }
    }

    private static void drawThemedName(Canvas canvas, Bitmap skin, JSONObject theme, Role role, JSONObject custom) {
        String style = theme.optString("nameStyle", "none");
        if ("none".equals(style)) return;
        String displayName = custom != null ? custom.optString("label", "") : roleDisplayName(role);
        if (displayName == null || displayName.trim().isEmpty()) return;
        JSONObject nb = theme.optJSONObject("nameBox");
        float nx = nb != null ? (float) nb.optDouble("x", 232) : 232f;
        float ny = nb != null ? (float) nb.optDouble("y", 688) : 688f;
        float nh = nb != null ? (float) nb.optDouble("h", 84) : 84f;
        float padX = nb != null ? (float) nb.optDouble("padX", 30) : 30f;
        float fontSize = nb != null ? (float) nb.optDouble("fontSize", 36) : 36f;
        int color = parseHexColor(nb != null ? nb.optString("color", "#ffd2dc") : "#ffd2dc", 0xFFFFD2DC);

        textPaint.setTextSize(fontSize);
        float textW = textPaint.measureText(displayName);
        float nw = Math.max(nh * 1.4f, textW + padX * 2f);

        if ("window_box".equals(style) && skin != null && "rmvxa_windowskin".equals(theme.optString("frameMode", ""))) {
            int scale = Math.max(1, (int) Math.round(theme.optDouble("windowScale", 2)));
            float backOp = Math.min(1f, (float) theme.optDouble("backOpacity", 0.84) + 0.05f);
            float tileOp = (float) theme.optDouble("tileOpacity", 0.22) * 0.8f;
            drawRmvxaWindow(canvas, skin, nx, ny, nw, nh, scale, backOp, tileOp, false);
        } else {
            fillPaint.setColor(0xD414141C);
            canvas.drawRoundRect(new RectF(nx, ny, nx + nw, ny + nh), 12f, 12f, fillPaint);
        }
        float tx = nx + (nw - textW) / 2f;
        float ty = ny + (nh - fontSize) / 2f;
        drawName(canvas, displayName, tx, ty, fontSize, color, Math.max(2, Math.round(fontSize * 0.06f)));
    }

    private static void drawRmvxaWindow(
            Canvas canvas, Bitmap skin,
            float x, float y, float w, float h,
            int scale, float backOpacity, float tileOpacity, boolean showArrow
    ) {
        if (skin.getWidth() < 128 || skin.getHeight() < 128) return;
        float pad = 4f * scale;
        RectF inner = new RectF(x + pad, y + pad, x + w - pad, y + h - pad);

        // 1. Background gradient (TL 64x64 stretched)
        Paint bgPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
        bgPaint.setAlpha(clampAlpha(backOpacity));
        canvas.drawBitmap(skin, new Rect(0, 0, 64, 64), inner, bgPaint);

        // 2. Tiled pattern (BL 64x64 tiled inside inner)
        if (tileOpacity > 0.01f) {
            Paint tilePaint = new Paint();
            tilePaint.setFilterBitmap(false);
            tilePaint.setAlpha(clampAlpha(backOpacity * tileOpacity));
            Rect tileSrc = new Rect(0, 64, 64, 128);
            float tileSize = 64f * scale;
            canvas.save();
            canvas.clipRect(inner);
            for (float ty = inner.top; ty < inner.bottom; ty += tileSize) {
                for (float tx = inner.left; tx < inner.right; tx += tileSize) {
                    canvas.drawBitmap(skin, tileSrc, new RectF(tx, ty, tx + tileSize, ty + tileSize), tilePaint);
                }
            }
            canvas.restore();
        }

        // 3. 9-slice border frame from TR 64x64 (tiled edges for crisp roses)
        pixelPaint.setFilterBitmap(false);
        pixelPaint.setAlpha(255);
        float c = 16f * scale;
        float e = 32f * scale;
        float midW = Math.max(0f, w - 2f * c);
        float midH = Math.max(0f, h - 2f * c);

        if (midW > 0f) {
            Rect topSrc = new Rect(80, 0, 112, 16);
            Rect botSrc = new Rect(80, 48, 112, 64);
            canvas.save();
            canvas.clipRect(x + c, y, x + w - c, y + c);
            for (float tx = x + c; tx < x + w - c; tx += e) {
                canvas.drawBitmap(skin, topSrc, new RectF(tx, y, tx + e, y + c), pixelPaint);
            }
            canvas.restore();

            canvas.save();
            canvas.clipRect(x + c, y + h - c, x + w - c, y + h);
            for (float tx = x + c; tx < x + w - c; tx += e) {
                canvas.drawBitmap(skin, botSrc, new RectF(tx, y + h - c, tx + e, y + h), pixelPaint);
            }
            canvas.restore();
        }
        if (midH > 0f) {
            Rect leftSrc = new Rect(64, 16, 80, 48);
            Rect rightSrc = new Rect(112, 16, 128, 48);
            canvas.save();
            canvas.clipRect(x, y + c, x + c, y + h - c);
            for (float ty = y + c; ty < y + h - c; ty += e) {
                canvas.drawBitmap(skin, leftSrc, new RectF(x, ty, x + c, ty + e), pixelPaint);
            }
            canvas.restore();

            canvas.save();
            canvas.clipRect(x + w - c, y + c, x + w, y + h - c);
            for (float ty = y + c; ty < y + h - c; ty += e) {
                canvas.drawBitmap(skin, rightSrc, new RectF(x + w - c, ty, x + w, ty + e), pixelPaint);
            }
            canvas.restore();
        }
        canvas.drawBitmap(skin, new Rect(64, 0, 80, 16), new RectF(x, y, x + c, y + c), pixelPaint);
        canvas.drawBitmap(skin, new Rect(112, 0, 128, 16), new RectF(x + w - c, y, x + w, y + c), pixelPaint);
        canvas.drawBitmap(skin, new Rect(64, 48, 80, 64), new RectF(x, y + h - c, x + c, y + h), pixelPaint);
        canvas.drawBitmap(skin, new Rect(112, 48, 128, 64), new RectF(x + w - c, y + h - c, x + w, y + h), pixelPaint);

        if (showArrow) {
            float aw = 16f * scale;
            canvas.drawBitmap(skin, new Rect(96, 64, 112, 80),
                    new RectF(x + w / 2f - aw / 2f, y + h - 12f * scale, x + w / 2f + aw / 2f, y + h + 4f * scale),
                    pixelPaint);
        }
    }

    private static int clampAlpha(float opacity) {
        return Math.max(0, Math.min(255, Math.round(opacity * 255f)));
    }

    private static int parseHexColor(String hex, int fallback) {
        try {
            return Color.parseColor(hex);
        } catch (Exception ignored) {
            return fallback;
        }
    }

    private static String roleDisplayName(Role role) {
        if (role == null) return "";
        StringBuilder sb = new StringBuilder();
        for (NamePart part : role.nameParts) sb.append(part.text);
        return sb.toString();
    }

    private static String normalizeBackgroundKey(String value) {
        if (value.isEmpty()) return "builtin-1";
        return value.matches("\\d+") ? "builtin-" + value : value;
    }

    private static String builtInBackgroundPath(String key) {
        for (int number = 1; number <= BUILT_IN_BACKGROUND_COUNT; number++) {
            if (key.equals("builtin-" + number)) return "background/c" + number + ".png";
        }
        return null;
    }

    private static Role findRole(String key) {
        for (Role role : ROLES) {
            if (role.key.equals(key)) return role;
        }
        return null;
    }

    private static JSONObject findItem(JSONArray items, String id) throws JSONException {
        for (int i = 0; i < items.length(); i++) {
            JSONObject item = items.getJSONObject(i);
            if (id.equals(item.getString("id"))) return item;
        }
        return null;
    }

    private static List<JSONObject> ownerEmotions(JSONArray items, String ownerId) throws JSONException {
        List<JSONObject> emotions = new ArrayList<>();
        for (int i = 0; i < items.length(); i++) {
            JSONObject item = items.getJSONObject(i);
            if (ownerId.equals(item.getString("ownerId"))) emotions.add(item);
        }
        Collections.sort(emotions, (a, b) -> Long.compare(a.optLong("order"), b.optLong("order")));
        return emotions;
    }

    /** Absolute paths come from AssetStore (custom assets); anything else is an APK asset. */
    private static Bitmap decode(Context context, String path) throws IOException {
        Bitmap bitmap;
        if (path.startsWith("/")) {
            bitmap = BitmapFactory.decodeFile(path);
        } else {
            try (InputStream input = context.getAssets().open(path)) {
                bitmap = BitmapFactory.decodeStream(input);
            }
        }
        if (bitmap == null) throw new IOException("素材无法加载：" + path);
        return bitmap;
    }

    private static void drawImage(Canvas canvas, Bitmap bitmap, double x, double y, double w, double h) {
        canvas.drawBitmap(bitmap, null, new RectF((float) x, (float) y, (float) (x + w), (float) (y + h)), bitmapPaint);
    }

    private static void drawImageCover(Canvas canvas, Bitmap bitmap, double x, double y, double w, double h) {
        double bw = Math.max(1, bitmap.getWidth());
        double bh = Math.max(1, bitmap.getHeight());
        double scale = Math.max(w / bw, h / bh);
        double sw = w / scale;
        double sh = h / scale;
        int left = (int) Math.round((bw - sw) / 2.0);
        int top = (int) Math.round((bh - sh) / 2.0);
        Rect src = new Rect(Math.max(0, left), Math.max(0, top),
                Math.min(bitmap.getWidth(), (int) Math.round(left + sw)),
                Math.min(bitmap.getHeight(), (int) Math.round(top + sh)));
        canvas.drawBitmap(bitmap, src, new RectF((float) x, (float) y, (float) (x + w), (float) (y + h)), bitmapPaint);
    }

    // Share the exact Android font metrics and line breaks with both WebView previews.
    static synchronized String dialogLayout(Context context, String value, int width, int height, int min, int max) {
        if (value == null || value.length() > 256 || width < 1 || width > 4096 || height < 1 || height > 4096
                || min < 1 || min > 200 || max < 1 || max > 300) return "";
        ensureFont(context);
        String text = trim(value);
        if (text.isEmpty()) text = " ";
        int size = fitFontSize(text, width, height, min, max);
        return new JSONArray().put(size).put(new JSONArray(wrapText(text, size, width))).toString();
    }

    private static void drawDialogText(
            Canvas canvas, String value,
            int left, int top, int right, int bottom,
            int minFont, int maxFont, int baseColor, int bracketColor
    ) {
        String text = trim(value);
        if (text.isEmpty()) text = " ";
        int maxWidth = Math.max(1, right - left);
        int maxHeight = Math.max(1, bottom - top);
        int size = fitFontSize(text, maxWidth, maxHeight, minFont, maxFont);
        List<String> lines = wrapText(text, size, maxWidth);
        int lineHeight = lineHeight(size);
        float y = top;
        float shadow = Math.max(2f, Math.min(4f, size * 0.045f));
        for (String line : lines) {
            drawSegmentedText(canvas, line, left, y, baseColor, bracketColor, shadow);
            y += lineHeight;
            if (y > bottom) break;
        }
    }

    private static int lineHeight(int size) {
        return (int) Math.round(size * 1.22);
    }

    private static int fitFontSize(String text, int maxWidth, int maxHeight, int minFont, int maxFont) {
        int low = minFont;
        int high = Math.max(minFont, maxFont);
        int best = minFont;
        while (low <= high) {
            int mid = (low + high) / 2;
            List<String> lines = wrapText(text, mid, maxWidth);
            int lineHeight = lineHeight(mid);
            float width = 0;
            for (String line : lines) width = Math.max(width, textPaint.measureText(line));
            if (width <= maxWidth && Math.max(lineHeight, lines.size() * lineHeight) <= maxHeight) {
                best = mid;
                low = mid + 1;
            } else {
                high = mid - 1;
            }
        }
        return best;
    }

    private static List<String> wrapText(String text, int size, float maxWidth) {
        textPaint.setTextSize(size);
        List<String> lines = new ArrayList<>();
        for (String paragraph : text.split("\\r?\\n", -1)) {
            wrapParagraph(paragraph, maxWidth, lines);
        }
        return lines;
    }

    private static void wrapParagraph(String paragraph, float maxWidth, List<String> lines) {
        List<String> units = new ArrayList<>();
        boolean hasSpace = paragraph.indexOf(' ') >= 0;
        if (hasSpace) {
            int start = 0;
            for (int i = 1; i <= paragraph.length(); i++) {
                if (i == paragraph.length() || isSpace(paragraph.charAt(i)) != isSpace(paragraph.charAt(start))) {
                    units.add(paragraph.substring(start, i));
                    start = i;
                }
            }
        } else {
            for (int i = 0; i < paragraph.length(); ) {
                int end = i + Character.charCount(paragraph.codePointAt(i));
                units.add(paragraph.substring(i, end));
                i = end;
            }
        }
        String buffer = "";
        int before = lines.size();
        for (String unit : units) {
            String trial = buffer + unit;
            if (textPaint.measureText(trial) <= maxWidth) {
                buffer = trial;
                continue;
            }
            if (!trim(buffer).isEmpty() || !hasSpace) lines.add(trimEnd(buffer));
            buffer = trimStart(unit);
            while (textPaint.measureText(buffer) > maxWidth && buffer.length() > 1) {
                String slice = "";
                for (int i = 0; i < buffer.length(); i += Character.charCount(buffer.codePointAt(i))) {
                    String next = slice + buffer.substring(i, i + Character.charCount(buffer.codePointAt(i)));
                    if (textPaint.measureText(next) > maxWidth) break;
                    slice = next;
                }
                // A narrow imported text box may fit less than one glyph.
                if (slice.isEmpty()) slice = buffer.substring(0, Character.charCount(buffer.codePointAt(0)));
                lines.add(slice);
                buffer = buffer.substring(slice.length());
            }
        }
        if (!buffer.isEmpty()) lines.add(trimEnd(buffer));
        if (lines.size() == before) lines.add("");
    }

    private static void drawSegmentedText(Canvas canvas, String line, float x, float y, int baseColor, int bracketColor, float shadow) {
        float baseline = y + TOP_TO_BASELINE * textPaint.getTextSize();
        boolean inBracket = false;
        float cursor = x;
        for (int i = 0; i < line.length(); ) {
            int codePoint = line.codePointAt(i);
            String character = line.substring(i, i + Character.charCount(codePoint));
            i += character.length();
            if (codePoint == '[' || codePoint == '【') inBracket = true;
            textPaint.setColor(TEXT_SHADOW);
            canvas.drawText(character, cursor + shadow, baseline + shadow, textPaint);
            textPaint.setColor(inBracket ? bracketColor : baseColor);
            canvas.drawText(character, cursor, baseline, textPaint);
            cursor += textPaint.measureText(character);
            if (codePoint == ']' || codePoint == '】') inBracket = false;
        }
    }

    private static void drawName(Canvas canvas, String text, double x, double y, double size, int color, int shadow) {
        if (text.isEmpty()) return;
        textPaint.setTextSize((float) size);
        float baseline = (float) y + TOP_TO_BASELINE * textPaint.getTextSize();
        textPaint.setColor(Color.BLACK);
        canvas.drawText(text, (float) x + shadow, baseline + shadow, textPaint);
        textPaint.setColor(color);
        canvas.drawText(text, (float) x, baseline, textPaint);
    }

    // JavaScript's whitespace set, which String.trim() and Character.isWhitespace() do not match.
    private static boolean isSpace(char c) {
        return c == '\t' || c == '\n' || c == 0x0B || c == '\f' || c == '\r' || c == 0xFEFF || Character.isSpaceChar(c);
    }

    private static String trimStart(String value) {
        int start = 0;
        while (start < value.length() && isSpace(value.charAt(start))) start++;
        return value.substring(start);
    }

    private static String trimEnd(String value) {
        int end = value.length();
        while (end > 0 && isSpace(value.charAt(end - 1))) end--;
        return value.substring(0, end);
    }

    private static String trim(String value) {
        return trimStart(trimEnd(value));
    }
}
