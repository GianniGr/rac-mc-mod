package com.github.giannigr.racmc.presentation.client.screen;

import com.github.giannigr.racmc.RacMcMod;
import java.awt.AWTError;
import java.awt.Frame;
import java.awt.GraphicsEnvironment;
import java.awt.HeadlessException;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.SwingUtilities;
import javax.swing.filechooser.FileNameExtensionFilter;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.Platform;
import org.lwjgl.util.tinyfd.TinyFileDialogs;

import static com.github.giannigr.racmc.presentation.client.screen.Rac1IsoInput.Status.*;
import static org.lwjgl.system.MemoryUtil.memAddress;

/** Optional client-only desktop integration; never changes JVM AWT settings. */
final class Rac1IsoChooser {
    private static final AtomicBoolean OPEN = new AtomicBoolean();

    private Rac1IsoChooser() {}

    /** One desktop dialog across screen instances. Completion may arrive on any thread. */
    static void open(String title, String filter, Consumer<Rac1IsoInput.Result> done) {
        if (Platform.get() == Platform.WINDOWS) {
            open(task -> Thread.ofPlatform().daemon().name("RACMC ISO chooser").start(task),
                    () -> windowsOutcome(Rac1IsoChooser::windowsGuiAvailable,
                            () -> showWindows(title, filter)), done);
        } else {
            open(SwingUtilities::invokeLater,
                    () -> attempt(GraphicsEnvironment::isHeadless, () -> showSwing(title, filter)), done);
        }
    }

    static void open(Executor executor, Supplier<Rac1IsoInput.Result> dialog, Consumer<Rac1IsoInput.Result> done) {
        if (!OPEN.compareAndSet(false, true)) {
            done.accept(Rac1IsoInput.Result.of(BUSY));
            return;
        }
        var failure = attempt(() -> false, () -> {
            executor.execute(() -> {
                Rac1IsoInput.Result result;
                try {
                    result = attempt(() -> false, dialog);
                } finally {
                    OPEN.set(false);
                }
                done.accept(result);
            });
            return null; // The scheduled task owns completion now.
        });
        if (failure != null) {
            OPEN.set(false);
            done.accept(failure);
        }
    }

    private static boolean windowsGuiAvailable() {
        if (TinyFileDialogs.tinyfd_getGlobalInt(TinyFileDialogs.tinyfd_forceConsole) != 0
                || TinyFileDialogs.tinyfd_getGlobalInt(TinyFileDialogs.tinyfd_winUtf8) != 1) {
            return false;
        }
        try (var stack = MemoryStack.stackPush()) {
            // The documented query returns a 0/1 pointer sentinel, not a string to decode.
            return TinyFileDialogs.ntinyfd_openFileDialog(
                    memAddress(stack.ASCII("tinyfd_query")), 0, 0, 0, 0, 0) == 1;
        }
    }

    private static String showWindows(String title, String filter) {
        try (var stack = MemoryStack.stackPush()) {
            var patterns = stack.pointers(memAddress(stack.ASCII("*.iso")));
            return TinyFileDialogs.tinyfd_openFileDialog(title, null, patterns, filter, false);
        }
    }

    static Rac1IsoInput.Result windowsOutcome(BooleanSupplier graphical, Supplier<String> dialog) {
        if (!graphical.getAsBoolean()) return Rac1IsoInput.Result.of(UNAVAILABLE);
        String selection = dialog.get();
        // TinyFD also returns null on native failure; it cannot distinguish that from cancel.
        if (selection == null) return Rac1IsoInput.Result.of(CANCELLED);
        try {
            Path path = Path.of(selection);
            return path.isAbsolute() ? new Rac1IsoInput.Result(SELECTED, path) : Rac1IsoInput.Result.of(FAILED);
        } catch (InvalidPathException invalid) {
            return Rac1IsoInput.Result.of(FAILED);
        }
    }

    static Rac1IsoInput.Result attempt(BooleanSupplier headless, Supplier<Rac1IsoInput.Result> dialog) {
        try {
            return headless.getAsBoolean() ? Rac1IsoInput.Result.of(UNAVAILABLE) : dialog.get();
        } catch (HeadlessException | LinkageError unavailable) {
            return Rac1IsoInput.Result.of(UNAVAILABLE);
        } catch (RuntimeException | AWTError failure) {
            // Exception messages can contain the file path.
            RacMcMod.LOGGER.warn("The disc image file chooser failed ({}).", failure.getClass().getSimpleName());
            return Rac1IsoInput.Result.of(FAILED);
        }
    }

    private static Rac1IsoInput.Result showSwing(String title, String filter) {
        var chooser = new JFileChooser();
        chooser.setDialogTitle(title);
        chooser.setFileFilter(new FileNameExtensionFilter(filter, "iso"));
        chooser.setAcceptAllFileFilterUsed(true);
        var parent = new JDialog((Frame) null, title, true);
        try {
            parent.setAlwaysOnTop(true);
            int code = chooser.showOpenDialog(parent);
            var file = code == JFileChooser.APPROVE_OPTION ? chooser.getSelectedFile() : null;
            return outcome(code, file == null ? null : file.toPath());
        } finally {
            parent.dispose();
        }
    }

    static Rac1IsoInput.Result outcome(int code, Path file) {
        if (code == JFileChooser.CANCEL_OPTION) return Rac1IsoInput.Result.of(CANCELLED);
        if (code == JFileChooser.APPROVE_OPTION && file != null && file.isAbsolute()) {
            return new Rac1IsoInput.Result(SELECTED, file);
        }
        return Rac1IsoInput.Result.of(FAILED);
    }
}
