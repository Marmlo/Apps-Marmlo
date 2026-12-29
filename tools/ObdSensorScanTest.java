import com.aatorque.stats.obd.ObdSensorScan;
import java.util.*;

public class ObdSensorScanTest {
    private static int n;
    private static void check(boolean yes, String message) { if(!yes) throw new AssertionError(message); n++; }
    @SuppressWarnings("unchecked")
    private static Map<String,Object> entry(ObdSensorScan scan, String pid) {
        return ((List<Map<String,Object>>)scan.snapshot(1).get("entries")).stream().filter(e->pid.equals(e.get("pid"))).findFirst().orElseThrow();
    }
    public static void main(String[] args) {
        ObdSensorScan scan = new ObdSensorScan(Set.of(0x0C,0x0D,0x20,0x2F,0x60,0x80,0x51),0);
        check(scan.nextPid()==0x0C,"only advertised work");
        scan.record(0x0C,"010C\r41 0C 0C 80\r>");
        check(scan.nextPid()==0x0D,"passive poll satisfies pending PID");
        scan.record(0x0C,"41 0C 19 00");
        check(entry(scan,"0C").get("min").equals(800.0)&&entry(scan,"0C").get("max").equals(1600.0),"decoded min/max");
        scan.record(0x0D,"41 0D 00");
        check(entry(scan,"0D").get("last").equals(0.0),"zero is valid");
        scan.record(0x2F,"41 2F 20\r41 2F 30");
        check(entry(scan,"2F").get("status").equals("multiple-replies"),"conflicting ECU values");
        scan.record(0x51,"0151\r41 51 01");
        check(entry(scan,"51").get("status").equals("raw-only"),"new raw PID preserved");
        scan.record(0x80,"41 80 80 00 00 01");
        check(scan.nextPid()==0x81,"advertised extension followed");
        scan.record(0x81,"NO DATA");
        check(entry(scan,"81").get("status").equals("no-valid-reply"),"empty result visible");
        check(scan.nextPid()==0xA0,"continuation follows only bitmap");
        scan.record(0xA0,"41 A0 00 00 00 00");
        check(!scan.running()&&scan.nextPid()==null&&scan.snapshot(1).get("state").equals("complete"),"finite completion");
        scan.record(0x0D,"41 0D 42");
        check(entry(scan,"0D").get("max").equals(0.0),"completed report frozen");
        ObdSensorScan stopped = new ObdSensorScan(Set.of(0x0D,0x2F),0);
        stopped.finish("interrupted-motion");
        stopped.record(0x0D,"41 0D 00");
        check(stopped.nextPid()==null,"movement stop prevents extra requests");
        check(stopped.snapshot(1).get("state").equals("interrupted-motion"),"partial report retained");
        ObdSensorScan malformed = new ObdSensorScan(Set.of(0x0C),0);
        malformed.record(0x0C,"41 0C FF\r49 02 01 DE AD BE EF\r");
        check(entry(malformed,"0C").get("status").equals("invalid"),"truncated known data not decoded");
        check(((List<?>)entry(malformed,"0C").get("examples")).size()==1,"only PID-specific mode 01 frames exported");
        ObdSensorScan longScan = new ObdSensorScan(Set.of(0x7C,0x65,0x03,0x80),0,true);
        longScan.record(0x7C,"00B\r0: 41 7C 01 03 E8 00\r1: 00 00 00 00 00");
        check(entry(longScan,"7C").get("status").equals("decoded"),"long response decoded");
        check(((Map<?,?>)entry(longScan,"7C").get("decodedSensors")).get("dpfTemp1").equals(60.0),"decoded fields exported");
        longScan.record(0x65,"41651510");
        check(entry(longScan,"65").get("status").equals("decoded"),"new gear status decoded from scan");
        check(((Map<?,?>)entry(longScan,"65").get("decodedSensors")).get("recommendedGear").equals(1.0),"recommended gear exported");
        longScan.record(0x03,"41030200");
        check(entry(longScan,"03").get("status").equals("raw-only"),"remaining raw data retained");
        check(longScan.snapshot(0).get("state").equals("complete"),"already discovered bitmaps skipped");
        System.out.println(n+" OBD sensor scanner assertions passed");
    }
}
