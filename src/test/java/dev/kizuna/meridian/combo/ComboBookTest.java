package dev.kizuna.meridian.combo;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Instant;
import java.util.List;

import static org.junit.Assert.*;

/** 连招池的增删改、上限、引用清理，以及文件读写、损坏保护和分档。 */
public final class ComboBookTest {
    private static final String A = "sample:a";
    private static final String B = "sample:b";
    private static final Instant NOW = Instant.parse("2026-12-10T00:00:00Z");
    private static final String WORLD = "world:test";
    private static final int KEY_THREE = 3;
    @Rule public final TemporaryFolder temporary = new TemporaryFolder();

    @Test
    public void stepsAreCappedByLimits() {
        // 第七式被拒，池子不变。
        var book = new ComboBook();
        int id = book.create("开门", ComboLimits.DEFAULT);
        for (int step = 1; step <= ComboLimits.DEFAULT_MAX_STEPS; step++) {
            book.insertStep(id, step, A, ComboLimits.DEFAULT);
        }
        assertThrows(IllegalArgumentException.class,
                () -> book.insertStep(id, 1, B, ComboLimits.DEFAULT));
        assertEquals(ComboLimits.DEFAULT_MAX_STEPS, book.find(id).orElseThrow().steps().size());
    }

    @Test
    public void combosAreCappedAndNamesUnique() {
        // 第九条、同名都拒绝。
        var book = new ComboBook();
        for (int index = 0; index < ComboLimits.DEFAULT_MAX_COMBOS; index++) {
            book.create("第" + index + "条", ComboLimits.DEFAULT);
        }
        assertThrows(IllegalArgumentException.class, () -> book.create("多一条", ComboLimits.DEFAULT));
        var fresh = new ComboBook();
        fresh.create("同名", ComboLimits.DEFAULT);
        assertThrows(IllegalArgumentException.class, () -> fresh.create("同名", ComboLimits.DEFAULT));
    }

    @Test
    public void deletingAComboClearsItsKeyAndLeftClick() {
        // 删掉以后数字键和左键都不再指向它；编号不复用。
        var book = new ComboBook();
        int id = book.create("开门", ComboLimits.DEFAULT);
        book.bindKey(KEY_THREE, id);
        book.selectLeftClick(id);
        book.delete(id);
        assertEquals(ComboBook.NONE, book.key(KEY_THREE));
        assertEquals(ComboBook.NONE, book.leftClick());
        assertNotEquals(id, book.create("再来", ComboLimits.DEFAULT));
    }

    @Test
    public void moveStepReorders() {
        // 第三式挪到第一式。
        var book = new ComboBook();
        int id = book.create("开门", ComboLimits.DEFAULT);
        book.insertStep(id, 1, A, ComboLimits.DEFAULT);
        book.insertStep(id, 2, A, ComboLimits.DEFAULT);
        book.insertStep(id, KEY_THREE, B, ComboLimits.DEFAULT);
        book.moveStep(id, KEY_THREE, 1);
        assertEquals(List.of(B, A, A), book.find(id).orElseThrow().steps());
    }

    @Test
    public void fileRoundTripKeepsEverything() throws Exception {
        // 写出再读回，连招、数字键、左键、上限、分档都一样。
        var profiles = new ComboProfiles(ComboLimits.DEFAULT);
        profiles.enter(WORLD, NOW);
        var book = profiles.book().orElseThrow();
        int id = book.create("开门", ComboLimits.DEFAULT);
        book.insertStep(id, 1, A, ComboLimits.DEFAULT);
        book.bindKey(KEY_THREE, id);
        book.selectLeftClick(id);
        var path = temporary.getRoot().toPath().resolve("combo.json");
        new ComboFile(path).save(profiles);
        var loaded = new ComboFile(path).load();
        assertEquals(WORLD, loaded.current());
        assertEquals(book, loaded.book().orElseThrow());
        assertEquals(ComboLimits.DEFAULT, loaded.limits());
    }

    @Test
    public void danglingReferenceIsTreatedAsCorruption() throws Exception {
        // 数字键指向不存在的连招：整份拒绝，原件保留，本会话不写回。
        var path = temporary.getRoot().toPath().resolve("combo.json");
        String text = """
                {"format_version": 1,
                 "limits": {"max_steps": 6, "max_combos": 8, "idle_reset_millis": 2000,
                            "stop_after_failures": 2},
                 "last_profile": "world:test",
                 "profiles": {"world:test": {"last_used": "2026-12-10T00:00:00Z", "combos": [],
                   "left_click": 0, "keys": [9, 0, 0, 0, 0, 0, 0, 0, 0, 0]}}}
                """;
        Files.writeString(path, text, StandardCharsets.UTF_8);
        var file = new ComboFile(path);
        assertThrows(IOException.class, file::load);
        assertFalse(file.writable());
        assertEquals(text, Files.readString(path, StandardCharsets.UTF_8));
    }

    @Test
    public void newProfileCopiesThePreviousOne() {
        // 首次进新档复制上一档，之后两档各改各的。
        var profiles = new ComboProfiles(ComboLimits.DEFAULT);
        profiles.enter(WORLD, NOW);
        int id = profiles.book().orElseThrow().create("开门", ComboLimits.DEFAULT);
        profiles.enter("server:other", NOW.plusSeconds(1));
        profiles.book().orElseThrow().delete(id);
        profiles.enter(WORLD, NOW.plusSeconds(2));
        assertTrue(profiles.book().orElseThrow().find(id).isPresent());
    }
}
