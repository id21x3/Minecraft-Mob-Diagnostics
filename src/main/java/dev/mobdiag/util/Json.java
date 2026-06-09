package dev.mobdiag.util;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

/**
 * Shared Gson instances. Gson is bundled with Minecraft, so the mod adds no
 * extra runtime dependency. Two configurations: pretty (config / meta / summary
 * files a human may open) and compact (one-line JSONL event records).
 */
public final class Json {

    public static final Gson PRETTY = new GsonBuilder()
            .setPrettyPrinting()
            .disableHtmlEscaping()
            .serializeSpecialFloatingPointValues()
            .create();

    public static final Gson COMPACT = new GsonBuilder()
            .disableHtmlEscaping()
            .serializeSpecialFloatingPointValues()
            .create();

    private Json() {
    }
}
