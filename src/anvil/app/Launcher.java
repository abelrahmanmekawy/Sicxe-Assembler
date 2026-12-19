package anvil.app;

import java.awt.Desktop;
import java.io.File;
import java.net.URI;
import java.util.List;

/** Opens the workbench in a browser, optionally as an app-style window (Edge or Chrome). */
final class Launcher {
    private Launcher() {}

    static void open(String url, boolean appWindow) {
        if (appWindow && openAppWindow(url)) return;
        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(URI.create(url));
                return;
            }
        } catch (Exception ignored) { /* fall through */ }
        String os = System.getProperty("os.name", "").toLowerCase();
        try {
            if (os.contains("win")) new ProcessBuilder("rundll32", "url.dll,FileProtocolHandler", url).start();
            else if (os.contains("mac")) new ProcessBuilder("open", url).start();
            else new ProcessBuilder("xdg-open", url).start();
        } catch (Exception e) {
            System.out.println("Open this address in your browser: " + url);
        }
    }

    private static boolean openAppWindow(String url) {
        List<String> candidates = List.of(
            "C:\\Program Files (x86)\\Microsoft\\Edge\\Application\\msedge.exe",
            "C:\\Program Files\\Microsoft\\Edge\\Application\\msedge.exe",
            "C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe",
            "C:\\Program Files (x86)\\Google\\Chrome\\Application\\chrome.exe",
            "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome",
            "/Applications/Microsoft Edge.app/Contents/MacOS/Microsoft Edge",
            "/usr/bin/google-chrome", "/usr/bin/chromium", "/usr/bin/chromium-browser", "/usr/bin/microsoft-edge");
        for (String c : candidates) {
            if (!new File(c).canExecute()) continue;
            try { new ProcessBuilder(c, "--app=" + url, "--window-size=1500,920").start(); return true; }
            catch (Exception ignored) { /* try the next one */ }
        }
        return false;
    }
}
