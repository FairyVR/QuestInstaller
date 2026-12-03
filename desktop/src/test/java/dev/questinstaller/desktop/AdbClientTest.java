package dev.questinstaller.desktop;

import org.junit.Test;
import java.io.IOException;
import static org.junit.Assert.*;

public class AdbClientTest {
    @Test public void selectsOnlyTheRequestedTransport() throws Exception {
        String list = "List of devices attached\n"
            + "another\tdevice product:phone transport_id:1\n"
            + "selected\tdevice product:quest model:Quest_3S transport_id:12\n";
        assertEquals("12", AdbClient.findTransport("selected", list));
        assertThrows(IOException.class, () -> AdbClient.findTransport("missing", list));
    }

    @Test public void refusesUnauthorizedOfflineAndUnidentifiableTransports() {
        for (String details : new String[] { "unauthorized transport_id:12", "offline transport_id:12", "device" }) {
            assertThrows(IOException.class, () -> AdbClient.findTransport("selected", "selected " + details));
        }
    }

    @Test public void requiresPackageManagerSuccessAndZeroExitCode() throws Exception {
        AdbClient.verifyInstall(0, "Performing Streamed Install\r\nSuccess\r\n", "");
        assertThrows(IOException.class, () -> AdbClient.verifyInstall(1, "Success", ""));
        assertThrows(IOException.class, () -> AdbClient.verifyInstall(0, "", "Success"));
        assertThrows(IOException.class, () -> AdbClient.verifyInstall(0, "Successfully sent bytes", ""));
    }

    @Test public void surfacesSigningConflicts() {
        String details = "Failure [INSTALL_FAILED_UPDATE_INCOMPATIBLE]";
        IOException error = assertThrows(IOException.class, () -> AdbClient.verifyInstall(1, "", details));
        assertTrue(error.getMessage().contains("Signing conflict"));
        assertTrue(error.getMessage().contains(details));
    }
}
