package dev.kizuna.meridian.combo;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.kizuna.meridian.combat.core.ProtectedJsonFile;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;

/**
 * 连招本地文件 {@code config/kizuna-meridian-combo.json} 的格式。文件保护（大小上限、损坏保留原件、整份替换）
 * 走战斗界面的 {@link ProtectedJsonFile}，和十槽同一套。
 */
public final class ComboFile {
    public static final int FORMAT_VERSION = 1;
    private final ProtectedJsonFile file;

    public ComboFile(Path path) {
        // 路径由客户端配置目录给。
        this.file = new ProtectedJsonFile(path, "meridian-combo-");
    }

    public ComboProfiles load() throws IOException {
        // 没有文件时用默认上限的空池；损坏时抛出，调用方提示并以空池继续，原件保留。
        return file.load(ComboFile::decode).orElseGet(() -> new ComboProfiles(ComboLimits.DEFAULT));
    }

    public boolean writable() {
        // 原件受保护时只在本会话生效。
        return file.writable();
    }

    public void save(ComboProfiles profiles) throws IOException {
        // 整份写回。
        file.save(encode(profiles));
    }

    static ComboProfiles decode(JsonObject root) {
        // 先认版本，再整份解码；任何字段不对都抛出。
        if (integer(root.get("format_version")) != FORMAT_VERSION) {
            throw new IllegalArgumentException("连招配置版本不受支持");
        }
        ComboLimits limits = decodeLimits(object(root.get("limits")));
        var profiles = new LinkedHashMap<String, ComboProfiles.Profile>();
        for (var entry : object(root.get("profiles")).entrySet()) {
            JsonObject profile = object(entry.getValue());
            Instant lastUsed = Instant.parse(string(profile.get("last_used")));
            profiles.put(entry.getKey(), new ComboProfiles.Profile(lastUsed, decodeBook(profile, limits)));
        }
        return new ComboProfiles(limits, string(root.get("last_profile")), profiles);
    }

    private static ComboLimits decodeLimits(JsonObject limits) {
        // 四项都要写全。
        return new ComboLimits(integer(limits.get("max_steps")), integer(limits.get("max_combos")),
                integer(limits.get("idle_reset_millis")), integer(limits.get("stop_after_failures")));
    }

    private static ComboBook decodeBook(JsonObject profile, ComboLimits limits) {
        // 一档的连招、十个数字键和左键连招。
        var combos = new ArrayList<Combo>();
        for (JsonElement element : array(profile.get("combos"))) {
            JsonObject combo = object(element);
            var steps = new ArrayList<String>();
            for (JsonElement step : array(combo.get("steps"))) {
                steps.add(string(step));
            }
            combos.add(new Combo(integer(combo.get("id")), string(combo.get("name")), steps));
        }
        var keys = new ArrayList<Integer>();
        for (JsonElement key : array(profile.get("keys"))) {
            keys.add(integer(key));
        }
        return new ComboBook(combos, keys, integer(profile.get("left_click")), limits);
    }

    static JsonObject encode(ComboProfiles profiles) {
        // 显式字段名保持格式稳定，不靠反射命名。
        var root = new JsonObject();
        root.addProperty("format_version", FORMAT_VERSION);
        root.add("limits", encodeLimits(profiles.limits()));
        root.addProperty("last_profile", profiles.current());
        var entries = new JsonObject();
        profiles.snapshot().forEach((key, profile) -> entries.add(key, encodeProfile(profile)));
        root.add("profiles", entries);
        return root;
    }

    private static JsonObject encodeLimits(ComboLimits limits) {
        // 四项上限照原样写回，玩家改过的值保留。
        var entry = new JsonObject();
        entry.addProperty("max_steps", limits.maxSteps());
        entry.addProperty("max_combos", limits.maxCombos());
        entry.addProperty("idle_reset_millis", limits.idleResetMillis());
        entry.addProperty("stop_after_failures", limits.stopAfterFailures());
        return entry;
    }

    private static JsonObject encodeProfile(ComboProfiles.Profile profile) {
        // 一档的全部内容。
        var entry = new JsonObject();
        entry.addProperty("last_used", profile.lastUsed().toString());
        var combos = new JsonArray();
        profile.book().combos().forEach(combo -> combos.add(encodeCombo(combo)));
        entry.add("combos", combos);
        entry.addProperty("left_click", profile.book().leftClick());
        var keys = new JsonArray();
        profile.book().keys().forEach(keys::add);
        entry.add("keys", keys);
        return entry;
    }

    private static JsonObject encodeCombo(Combo combo) {
        // 编号、名字、步骤。
        var entry = new JsonObject();
        entry.addProperty("id", combo.id());
        entry.addProperty("name", combo.name());
        var steps = new JsonArray();
        combo.steps().forEach(steps::add);
        entry.add("steps", steps);
        return entry;
    }

    private static JsonObject object(JsonElement element) {
        // 缺字段或类型不对一律按损坏处理。
        if (element == null || !element.isJsonObject()) {
            throw new IllegalArgumentException("连招配置字段必须是对象");
        }
        return element.getAsJsonObject();
    }

    private static JsonArray array(JsonElement element) {
        // 同上。
        if (element == null || !element.isJsonArray()) {
            throw new IllegalArgumentException("连招配置字段必须是数组");
        }
        return element.getAsJsonArray();
    }

    private static String string(JsonElement element) {
        // 不接受 Gson 把数字隐式当字符串。
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()) {
            throw new IllegalArgumentException("连招配置字段必须是字符串");
        }
        return element.getAsString();
    }

    private static int integer(JsonElement element) {
        // 只接受整数，不接受小数或数字字符串。
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
            throw new IllegalArgumentException("连招配置字段必须是整数");
        }
        double value = element.getAsDouble();
        if (value != Math.rint(value) || Math.abs(value) > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("连招配置字段必须是整数");
        }
        return (int) value;
    }
}
