package dev.round.wristback;

import static org.junit.Assert.*;
import java.io.File;
import java.util.Set;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.Test;
import org.w3c.dom.Element;

/** Check the app's declarations independently of hardware and the Android framework. */
public class PairingManifestTest {
    private static final String ANDROID = "http://schemas.android.com/apk/res/android";

    @Test public void pairingRemainsPrivateAndCannotAdministerAndroid() throws Exception {
        var factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        var manifest = factory.newDocumentBuilder().parse(new File("src/main/AndroidManifest.xml"));
        var app = (Element) manifest.getElementsByTagName("application").item(0);
        assertEquals("false", app.getAttributeNS(ANDROID, "allowBackup"));
        assertEquals("false", app.getAttributeNS(ANDROID, "fullBackupContent"));
        var activities = app.getElementsByTagName("activity");
        int count = 0;
        for (int i = 0; i < activities.getLength(); i++) {
            var activity = (Element) activities.item(i);
            if (!".PairActivity".equals(activity.getAttributeNS(ANDROID, "name"))) continue;
            count++;
            assertEquals("false", activity.getAttributeNS(ANDROID, "exported"));
            assertEquals(":pairing", activity.getAttributeNS(ANDROID, "process"));
        }
        assertEquals(1, count);
        assertEquals("127.0.0.1", PairSession.LOOPBACK);
        var service = factory.newDocumentBuilder().parse(
                new File("src/main/res/xml/wrist_service.xml")).getDocumentElement();
        assertEquals("typeWindowStateChanged", service.getAttributeNS(ANDROID, "accessibilityEventTypes"));
        for (String option : new String[]{"canRetrieveWindowContent", "canPerformGestures",
                "canRequestFilterKeyEvents"}) {
            assertEquals(option, "false", service.getAttributeNS(ANDROID, option));
        }
        var restricted = Set.of("android.permission.WRITE_SECURE_SETTINGS",
                "android.permission.MANAGE_DEBUGGING", "android.permission.MANAGE_ACCESSIBILITY");
        var permissions = manifest.getElementsByTagName("uses-permission");
        for (int i = 0; i < permissions.getLength(); i++) {
            String name = ((Element) permissions.item(i)).getAttributeNS(ANDROID, "name");
            assertFalse(name, restricted.contains(name));
        }
    }
}
