package com.aatorque.stats.obd;

import java.util.Map;
import java.util.Set;

public class ObdPedalSmokeTest {
    private static void check(boolean value, String name) {
        if (!value) throw new AssertionError(name);
    }
    private static ObdProtocol.Pid pid(int id) {
        return ObdProtocol.PIDS.stream().filter(p -> p.id == id).findFirst().orElseThrow();
    }
    public static void main(String[] args) {
        check(ObdProtocol.decode(pid(0x5A), "41 5A 00") == 0.0, "relative pedal at zero");
        check(ObdProtocol.decode(pid(0x5A), "41 5A FF") == 100.0, "relative pedal at full scale");
        check(ObdProtocol.decode(pid(0x4A), "414A33") == 20.0, "absolute E channel");
        check(ObdProtocol.decode(pid(0x4B), "414BFF") == 100.0, "absolute F channel");
        check(ObdProtocol.decode(pid(0x5A), "NO DATA") == null, "unsupported returns no reading");
        check(ObdProtocol.decode(pid(0x5A), "415A00\r415AFF") == null, "conflicting ECU responses rejected");
        check(ObdProtocol.derived(Map.of("acceleratorRelative", 0.0, "acceleratorD", 21.0)).get("accelerator") == 0.0, "relative preferred");
        check(ObdProtocol.derived(Map.of("acceleratorE", 25.0)).get("accelerator") == 25.0, "alternate channel available");
        check(!ObdProtocol.derived(Map.of("speed", 0.0)).containsKey("brake"), "no fabricated brake signal");
        check(ObdProtocol.sensorKeys(Set.of(0x49, 0x5A)).equals(Set.of("accelerator","acceleratorD","acceleratorRelative")), "stable dashboard key");
        System.out.println("10 OBD pedal assertions passed");
    }
}
