package dev.kizuna.meridian.combo;

import java.time.Instant;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * 按世界分档的连招池，分档键和十槽相同（多人 server:地址，单人 world:存档目录）。
 * 首次进入新档复制上一档，否则为空；最多 64 档，超限淘汰最久没用的档，当前档不淘汰。只在客户端线程用。
 */
public final class ComboProfiles {
    public static final int MAX_PROFILES = 64;

    /** 一档：上次进入的时刻和这一档的连招池。 */
    public record Profile(Instant lastUsed, ComboBook book) { }

    private final Map<String, Profile> profiles = new LinkedHashMap<>();
    private final ComboLimits limits;
    private String current = "";

    public ComboProfiles(ComboLimits limits) {
        // 新文件：没有分档，上限用给定的。
        this.limits = limits;
    }

    public ComboProfiles(ComboLimits limits, String current, Map<String, Profile> profiles) {
        // 从文件恢复；上次所在的档可以已被淘汰，此时为空串。
        this.limits = limits;
        this.current = current;
        this.profiles.putAll(profiles);
        if (profiles.size() > MAX_PROFILES) {
            throw new IllegalArgumentException("连招分档超过 " + MAX_PROFILES + " 个");
        }
    }

    public ComboLimits limits() {
        // 编辑和执行都读同一份上限。
        return limits;
    }

    public void enter(String key, Instant now) {
        // 进世界：已有档更新时刻；新档复制上一档；再按 LRU 淘汰。
        Profile existing = profiles.get(key);
        ComboBook book;
        if (existing != null) {
            book = existing.book();
        } else {
            book = Optional.ofNullable(profiles.get(current)).map(previous -> previous.book().copy())
                    .orElseGet(ComboBook::new);
        }
        profiles.put(key, new Profile(now, book));
        current = key;
        evict();
    }

    public Optional<ComboBook> book() {
        // 当前档的连招池；还没进世界时为空。
        return Optional.ofNullable(profiles.get(current)).map(Profile::book);
    }

    public String current() {
        // 上次所在的档，写回文件用。
        return current;
    }

    public Map<String, Profile> snapshot() {
        // 只读视图，写文件用。
        return Map.copyOf(profiles);
    }

    private void evict() {
        // 只淘汰非当前档里最久没用的；时刻相同也不碰当前档。
        while (profiles.size() > MAX_PROFILES) {
            String oldest = profiles.entrySet().stream()
                    .filter(entry -> !entry.getKey().equals(current))
                    .min(Comparator.comparing(entry -> entry.getValue().lastUsed()))
                    .orElseThrow()
                    .getKey();
            profiles.remove(oldest);
        }
    }
}
