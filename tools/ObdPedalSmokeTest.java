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
        Map<String,Double> fresh=Map.of("acceleratorD",14.9,"acceleratorE",15.3);
        check(ObdProtocol.selectPedalChannel(null,fresh,Map.of()).equals("acceleratorD"),"initial absolute channel");
        check(ObdProtocol.selectPedalChannel("acceleratorD",fresh,Map.of("acceleratorD",0.0,"acceleratorE",0.4)).equals("acceleratorD"),"ignore tiny variation");
        check(ObdProtocol.selectPedalChannel("acceleratorD",fresh,Map.of("acceleratorD",0.0,"acceleratorE",9.0)).equals("acceleratorE"),"switch to responsive alternative");
        check(ObdProtocol.selectPedalChannel("acceleratorE",fresh,Map.of("acceleratorD",10.0,"acceleratorE",9.0)).equals("acceleratorE"),"responsive source stable");
        check(ObdProtocol.selectPedalChannel("acceleratorE",Map.of("acceleratorD",15.0),Map.of()).equals("acceleratorD"),"missing channel not retained");
        check(ObdProtocol.selectPedalChannel("acceleratorE",Map.of("acceleratorD",15.0,"acceleratorRelative",0.0),Map.of()).equals("acceleratorRelative"),"prefer fresh relative");
        check(ObdProtocol.selectPedalChannel("acceleratorD",Map.of("throttle",15.0,"driverDemandTorque",10.0),Map.of())==null,"no proxy pedal");
        System.out.println("17 OBD pedal assertions passed");
    }
}
