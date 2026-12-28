import com.aatorque.stats.obd.ObdProtocol;
import java.util.*;

public class ObdProtocolTest {
    static int count;
    static void check(boolean ok,String name){if(!ok)throw new AssertionError(name);count++;}
    static ObdProtocol.Pid pid(int id){return ObdProtocol.PIDS.stream().filter(p->p.id==id).findFirst().orElseThrow();}
    static void value(int id,String raw,double expected){Double v=ObdProtocol.decode(pid(id),raw);check(v!=null&&Math.abs(v-expected)<1e-8,"PID "+Integer.toHexString(id));}
    public static void main(String[] args){
        value(0x01,"41010007E100",0);
        value(0x01,"41018307E100",131);
        for (String bad : Arrays.asList("NO DATA","410100","41010007E100\r41018307E100"))
            check(ObdProtocol.decode(pid(0x01),bad)==null,"invalid/conflicting monitor status");
        for (int a : new int[]{0,3,128,131,255}){
            Map<String,Double> result=ObdProtocol.derived(Map.of("monitorStatus",(double)a));
            check(result.get("milStatus")==((a&128)!=0?1.0:0.0)&&result.get("dtcCount")== (double)(a&127)&&!result.containsKey("monitorStatus"),"MIL and DTC count");
        }
        check(!ObdProtocol.derived(Map.of()).containsKey("milStatus"),"missing PID01 not fake off");
        check(!ObdProtocol.derived(Map.of("monitorStatus",256.0)).containsKey("dtcCount"),"invalid status byte");
        check(ObdProtocol.sensorKeys(Set.of(1)).equals(Set.of("milStatus","dtcCount")),"advertised monitor instruments");
        value(0x0C,"010C\rSEARCHING...\r41 0C 1A F8\r>",1726);
        value(0x0D,"410D50>",80);
        value(0x04,"41 04 FF",100);
        value(0x05,"41 05 7B",83);
        value(0x06,"41 06 80",0);
        value(0x06,"41 06 00",-100);
        value(0x07,"41 07 A0",25);
        value(0x07,"41 07 FF",127*100.0/128);
        value(0x0E,"41 0E 80",0);
        value(0x0E,"41 0E 9E",15);
        value(0x0B,"41 0B B4",180);
        value(0x0F,"41 0F 3C",20);
        value(0x10,"41 10 07 D0",20);
        value(0x11,"41 11 80",128*100.0/255);
        value(0x23,"41 23 19 64",650);
        value(0x2F,"41 2F FF",100);
        value(0x33,"41 33 64",100);
        value(0x42,"41 42 30 D4",12.5);
        value(0x46,"41 46 20",-8);
        value(0x49,"41 49 00",0);
        value(0x5C,"41 5C 82",90);
        value(0x5E,"41 5E 00 64",5);
        value(0x62,"41 62 9B",30);
        value(0x63,"41 63 01 2C",300);
        for(String bad:Arrays.asList("NO DATA","7F 01 12","41 0C 1A","41 0D 50","41 0C ZZ FF","010C","41 0C 1A F8\r41 0C 1B F8"))check(ObdProtocol.decode(pid(0x0C),bad)==null,"reject "+bad);
        value(0x0C,"41 0C 1A F8\r41 0C 1A F8",1726);
        check(ObdProtocol.supported("410080000001\r410000100000",0).equals(new LinkedHashSet<>(Arrays.asList(1,32,12))),"bitmap union and extension");
        check(ObdProtocol.supported("41 20 80 00 00 01",32).equals(Set.of(33,64)),"next bitmap range");
        check(ObdProtocol.supported("NO DATA",0).isEmpty(),"no supported PIDs");
        Map<String,Double> values=ObdProtocol.derived(Map.of("map",180.0,"baro",100.0,"rpm",3000.0,"torquePercent",50.0,"torqueReference",300.0,"speed",80.0,"fuelRate",4.0));
        check(Math.abs(values.get("boost")-.8)<1e-8,"boost derived");check(values.get("torque")==150,"torque derived");check(Math.abs(values.get("power")-15*Math.PI)<1e-8,"power derived");check(values.get("fuelNow")==5,"fuel per distance");
        check(!ObdProtocol.derived(Map.of("speed",0.0,"fuelRate",1.0)).containsKey("fuelNow"),"no division at idle");
        check(!ObdProtocol.derived(Map.of("map",180.0)).containsKey("boost"),"no assumed barometer");
        check(!ObdProtocol.derived(Map.of("rpm",3000.0,"torquePercent",50.0)).containsKey("power"),"no invented torque");
        check(!ObdProtocol.sensorKeys(Set.of(0x0D)).contains("fuelNow"),"unsupported fuel absent");
        check(ObdProtocol.sensorKeys(Set.of(0x0D,0x5E)).containsAll(Set.of("speed","fuelRate","fuelNow","fuelAvg","distance")),"derived discovery");
        check(!ObdProtocol.sensorKeys(Set.of(0x5B)).contains("evSoc"),"no incorrect hybrid SOC mapping");
        check(ObdProtocol.command(0x0C).equals("010C"),"read-only command");
        check(Math.abs(values.get("engineHp")-values.get("power")*1000/745.699871582)<1e-8,"mechanical hp");
        check(Math.abs(values.get("engineCv")-values.get("power")*1000/735.49875)<1e-8,"metric CV");
        check(values.get("baro")==100,"barometric pressure exposed");
        check(!ObdProtocol.derived(Map.of("rpm",3000.0,"torquePercent",50.0)).containsKey("engineHp"),"no invented hp");
        check(ObdProtocol.sensorKeys(Set.of(0x0C,0x62,0x63)).containsAll(Set.of("power","engineHp","engineCv")),"power units advertised together");
        check(!ObdProtocol.sensorKeys(Set.of(0x0C,0x62)).contains("engineHp"),"hp requires reference torque");
        check(ObdProtocol.sensorKeys(Set.of(0x06,0x07,0x0E,0x33)).containsAll(Set.of("shortFuelTrim","longFuelTrim","sparkAdvance","baro")),"new PID discovery");
        System.out.println(count+" OBD decoder assertions passed");
    }
}
