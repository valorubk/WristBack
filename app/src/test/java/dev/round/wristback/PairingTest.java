package dev.round.wristback;

import static org.junit.Assert.*;
import java.net.InetAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.Test;

public class PairingTest {
    @Test public void onlyPortsAndLocalAddresses() throws Exception {
        assertEquals(1024, LocalPorts.port("1024"));
        assertEquals(65535, LocalPorts.port("65535"));
        for (String s : new String[]{"0","1023","65536","50000;","-1111","8010 ","1.2.3.4:9000"}) {
            assertEquals(0, LocalPorts.port(s));
        }
        assertTrue(LocalPorts.local(InetAddress.getByName("127.0.0.1")));
        assertFalse(LocalPorts.local(InetAddress.getByName("0.0.0.0")));
        assertFalse(LocalPorts.local(InetAddress.getByName("192.0.2.15")));
        assertFalse(LocalPorts.local(InetAddress.getByName("224.0.0.251")));
    }

    // Execute the exact fixed script against a local stub. No device or user settings.
    private static String run(String original, String mode) throws Exception {
        Path state=Files.createTempFile("lab-settings-", ".txt");
        try {
            Files.write(state,original.getBytes());
            String stub="""
                    settings() {
                      [ "$1" = "--user" ] && [ "$2" = current ] && [ "$4" = secure ] &&
                        [ "$5" = enabled_accessibility_services ] || exit 10
                      case "$3" in
                        get) [ "$mode" != denied ] || return 8
                             cat "$state"
                             if [ "$mode" = race ]; then printf 'other/.Active' >"$state"; fi ;;
                        put) [ "$mode" != readonly ] || return 9
                             printf '%s' "$6" >"$state" ;;
                        *) exit 10 ;;
                      esac
                    }
                    """;
            var command = new ProcessBuilder("/bin/sh","-c",stub+ServiceActivation.SCRIPT);
            command.environment().put("state",state.toString());
            command.environment().put("mode",mode);
            var process=command.redirectErrorStream(true).start();
            String result=new String(process.getInputStream().readAllBytes()).trim();
            int code=process.waitFor();
            if(mode.equals("ok")) {assertEquals(0,code); assertEquals("LISTED",result);}
            else {assertNotEquals(0,code); assertEquals("",result);}
            return new String(Files.readAllBytes(state));
        } finally { Files.deleteIfExists(state); }
    }
    @Test public void appendOnlyAndIdempotent() throws Exception {
        String entry=ServiceActivation.SERVICE;
        assertEquals(entry,run("null","ok"));
        assertEquals(entry,run("","ok"));
        String full="dev.round.wristback/dev.round.wristback.WristService";
        assertEquals(full,run(full,"ok"));
        assertEquals("one/.Service:"+full,run("one/.Service:"+full,"ok"));
        String old="first.app/.Active:second/second.Demo$Sub";
        assertEquals(old+":"+entry,run(old,"ok"));
        assertEquals(old+":"+entry,run(old+":"+entry,"ok"));
    }
    @Test public void failedOrChangedReadNeverOverwrites() throws Exception {
        for(String mode:new String[]{"readonly","denied","invalid"}) {
            String input=mode.equals("invalid")?"unrecognized response":"original/.Service";
            assertEquals(input,run(input,mode));
        }
        assertEquals("a/.A\nb/.B",run("a/.A\nb/.B","invalid"));
        assertEquals("other/.Active",run("original/.Service","race"));
    }
}
