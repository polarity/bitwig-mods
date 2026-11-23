package com.bitwig.mods.agentbridge;

import com.sun.jna.Function;
import com.sun.jna.Native;
import com.sun.jna.NativeLibrary;
import com.sun.jna.Pointer;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef.DWORD;
import com.sun.jna.platform.win32.WinDef.HWND;
import com.sun.jna.ptr.IntByReference;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Reads this Bitwig process's visible Win32 windows without dispatching into Bitwig's UI queue. */
final class WindowsUi {
    private static final int GW_OWNER = 4;
    private static final long PID = ProcessHandle.current().pid();
    private static final boolean WINDOWS = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows");
    private static volatile boolean unavailable;

    private static final class Captions {
        static final Function READ = find();

        private static Function find() {
            try {
                // Read the stored caption without sending WM_GETTEXT to an unresponsive same-process window.
                return NativeLibrary.getInstance("user32").getFunction("InternalGetWindowText", Function.ALT_CONVENTION);
            } catch (UnsatisfiedLinkError unavailable) {
                return null;
            }
        }
    }

    record Window(long handle, String title, long owner, boolean enabled, boolean focused, boolean dialog) {}

    private WindowsUi() {}

    static List<Window> visibleWindows() {
        if (!WINDOWS || unavailable) return null;
        try {
            var user = User32.INSTANCE;
            var windows = new ArrayList<Window>();
            var threadPid = new IntByReference();
            long foreground = value(user.GetForegroundWindow());
            user.EnumWindows((handle, ignored) -> {
                if (!user.IsWindowVisible(handle)) return true;
                if (user.GetWindowThreadProcessId(handle, threadPid) == 0
                        || Integer.toUnsignedLong(threadPid.getValue()) != PID) return true;
                var className = new char[256];
                user.GetClassName(handle, className, className.length);
                long address = value(handle);
                windows.add(new Window(address, caption(handle), value(user.GetWindow(handle, new DWORD(GW_OWNER))),
                        user.IsWindowEnabled(handle), address == foreground, "#32770".equals(Native.toString(className))));
                return true;
            }, null);
            return windows;
        } catch (RuntimeException | LinkageError failure) {
            unavailable = true;
            AgentBridge.MOD.log("could not inspect native Windows dialogs", failure);
            return null;
        }
    }

    private static String caption(HWND handle) {
        if (Captions.READ == null) return "";
        var buffer = new char[1024];
        Captions.READ.invokeInt(new Object[] {handle, buffer, buffer.length});
        return Native.toString(buffer);
    }

    private static long value(HWND handle) {
        return handle == null ? 0 : Pointer.nativeValue(handle.getPointer());
    }

    static String id(long handle) { return "window-" + Long.toUnsignedString(handle, 16); }
}
