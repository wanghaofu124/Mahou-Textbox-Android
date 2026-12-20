package com.mahou.textbox;

import android.content.Context;

import org.json.JSONException;
import org.json.JSONObject;

/** Everything StickerRenderer needs to draw one image. */
final class RenderParams {
    final String text;
    final String characterKey;
    final String emotion;
    final String backgroundKey;
    final String gameKey;
    final int width;

    RenderParams(String text, String characterKey, String emotion, String backgroundKey, int width) {
        this(text, characterKey, emotion, backgroundKey, "", width);
    }

    RenderParams(String text, String characterKey, String emotion, String backgroundKey, String gameKey, int width) {
        this.text = text;
        this.characterKey = characterKey;
        this.emotion = emotion;
        this.backgroundKey = backgroundKey;
        this.gameKey = gameKey == null ? "" : gameKey;
        this.width = width;
    }

    boolean sameImage(RenderParams other) {
        return width == other.width && text.equals(other.text) && gameKey.equals(other.gameKey)
                && characterKey.equals(other.characterKey) && emotion.equals(other.emotion)
                && backgroundKey.equals(other.backgroundKey);
    }

    static RenderParams fromState(Context context, int width) throws JSONException {
        JSONObject state = new JSONObject(GeneratorStateStore.read(context));
        return new RenderParams(
                state.getString("text"),
                state.getString("character"),
                state.getString("emotion"),
                state.getString("background"),
                state.optString("game", ""),
                width);
    }
}
