package dev.round.wristback;

import static org.junit.Assert.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Set;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.Test;
import org.w3c.dom.Element;

/** Source manifest contracts. Verify merged permissions separately on each packaged APK. */
public class RecoveryManifestTest {
    private static final String ANDROID = "http://schemas.android.com/apk/res/android";
    private static final String WRITE = "android.permission.WRITE_SECURE_SETTINGS";
    private static final Path SRC = Paths.get("src");
    private static final Path MAIN = SRC.resolve("main/AndroidManifest.xml");
    private static final Path PERSONAL = SRC.resolve("personal/AndroidManifest.xml");

    private static Element read(Path path) throws Exception {
        var factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        return factory.newDocumentBuilder().parse(path.toFile()).getDocumentElement();
    }

    private static Element only(Element parent, String tag) {
        var matches = parent.getElementsByTagName(tag);
        assertEquals(tag, 1, matches.getLength());
        return (Element) matches.item(0);
    }

    private static String name(Element node) {
        return node.getAttributeNS(ANDROID, "name");
    }

    @Test public void bothScreensLeaveRecentsButLauncherAndPrivatePairingStayAvailable()
            throws Exception {
        Element app = only(read(MAIN), "application");
        assertNotEquals("false", app.getAttributeNS(ANDROID, "enabled"));
        var activities = app.getElementsByTagName("activity");
        assertEquals(2, activities.getLength());
        boolean launcher = false, pairing = false;
        for (int i = 0; i < activities.getLength(); i++) {
            Element activity = (Element) activities.item(i);
            assertEquals(name(activity), "true", activity.getAttributeNS(ANDROID, "excludeFromRecents"));
            assertEquals("true", activity.getAttributeNS(ANDROID, "autoRemoveFromRecents"));
            assertNotEquals("false", activity.getAttributeNS(ANDROID, "enabled"));
            assertEquals("dev.round.wristback", activity.getAttributeNS(ANDROID, "taskAffinity"));
            if (".MainActivity".equals(name(activity))) {
                launcher = true;
                assertEquals("true", activity.getAttributeNS(ANDROID, "exported"));
                assertEquals("singleTop", activity.getAttributeNS(ANDROID, "launchMode"));
                Element filter = only(activity, "intent-filter");
                assertEquals("android.intent.action.MAIN", name(only(filter, "action")));
                assertEquals("android.intent.category.LAUNCHER", name(only(filter, "category")));
            } else if (".PairActivity".equals(name(activity))) {
                pairing = true;
                assertEquals("false", activity.getAttributeNS(ANDROID, "exported"));
                assertEquals(":pairing", activity.getAttributeNS(ANDROID, "process"));
                assertEquals(0, activity.getElementsByTagName("intent-filter").getLength());
            }
        }
        assertTrue(launcher && pairing);
    }

    @Test public void noBootReceiverOrAdditionalBackgroundEntryPoint() throws Exception {
        Element manifest = read(MAIN);
        Element app = only(manifest, "application");
        for (String tag : Set.of("receiver", "provider", "activity-alias")) {
            assertEquals(tag, 0, app.getElementsByTagName(tag).getLength());
        }
        Element service = only(app, "service");
        assertEquals(".WristService", name(service));
        assertEquals("android.permission.BIND_ACCESSIBILITY_SERVICE",
                service.getAttributeNS(ANDROID, "permission"));
        assertEquals("android.accessibilityservice.AccessibilityService",
                name(only(only(service, "intent-filter"), "action")));
    }

    @Test public void personalOverlayOnlyAddsSecureSettingsPermission() throws Exception {
        Element overlay = read(PERSONAL);
        assertEquals("manifest", overlay.getTagName());
        Element grant = only(overlay, "uses-permission");
        assertEquals(WRITE, name(grant));
        assertEquals(1, overlay.getElementsByTagName("*").getLength());
        assertFalse(grant.hasAttributeNS(ANDROID, "maxSdkVersion"));
        assertFalse(grant.hasAttributeNS("http://schemas.android.com/tools", "node"));
    }

    @Test public void otherSourceSetsCannotRequestRecoveryOrBootPrivileges() throws Exception {
        var restricted = Set.of(WRITE, "android.permission.RECEIVE_BOOT_COMPLETED",
                "android.permission.MANAGE_ACCESSIBILITY", "android.permission.MANAGE_DEBUGGING");
        try (var sourceSets = Files.newDirectoryStream(SRC)) {
            for (Path sourceSet : sourceSets) {
                Path path = sourceSet.resolve("AndroidManifest.xml");
                if (path.equals(PERSONAL) || !Files.isRegularFile(path)) continue;
                var elements = read(path).getElementsByTagName("*");
                for (int i = 0; i < elements.getLength(); i++) {
                    Element node = (Element) elements.item(i);
                    // Also catch uses-permission-sdk-23 and other versioned declarations.
                    if (node.getTagName().startsWith("uses-permission")) {
                        assertFalse(path + " requests " + name(node), restricted.contains(name(node)));
                    }
                }
            }
        }
    }
}
