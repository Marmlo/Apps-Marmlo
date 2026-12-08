package com.aatorque.stats.obd;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** SAE J1979 Mode 01 only. ELM output with headers off, spaces on or off. */
public final class ObdProtocol {
    private ObdProtocol() {}
    public static final class Pid {
        public final int id, bytes;
        public final String key;
        Pid(int id, int bytes, String key) { this.id=id; this.bytes=bytes; this.key=key; }
    }
    public static final List<Pid> PIDS;
    static {
        List<Pid> p=new ArrayList<>();
        p.add(new Pid(0x0D,1,"speed")); p.add(new Pid(0x0C,2,"rpm"));
        p.add(new Pid(0x04,1,"load")); p.add(new Pid(0x05,1,"coolant"));
        p.add(new Pid(0x06,1,"shortFuelTrim")); p.add(new Pid(0x07,1,"longFuelTrim"));
        p.add(new Pid(0x0E,1,"sparkAdvance"));
        p.add(new Pid(0x0B,1,"map")); p.add(new Pid(0x0F,1,"intake"));
        p.add(new Pid(0x10,2,"maf")); p.add(new Pid(0x11,1,"throttle"));
        p.add(new Pid(0x23,2,"fuelPressure")); p.add(new Pid(0x2F,1,"fuelLevel"));
        p.add(new Pid(0x33,1,"baro")); p.add(new Pid(0x42,2,"voltage"));
        p.add(new Pid(0x46,1,"ambient")); p.add(new Pid(0x49,1,"accelerator"));
        p.add(new Pid(0x5C,1,"oil")); p.add(new Pid(0x5E,2,"fuelRate"));
        p.add(new Pid(0x62,1,"torquePercent")); p.add(new Pid(0x63,2,"torqueReference"));
        PIDS=Collections.unmodifiableList(p);
    }
    public static String command(int pid) {
        return String.format(Locale.US,"01%02X",pid);
    }
    /** Ignore echoes, status lines, incomplete frames and negative responses. */
    public static List<int[]> frames(String raw,int pid,int bytes) {
        List<int[]> result=new ArrayList<>();
        if(raw==null||bytes<1||bytes>8)return result;
        String prefix=String.format(Locale.US,"41%02X",pid);
        for(String line:raw.toUpperCase(Locale.US).split("[\\r\\n>]+")) {
            String clean=line.trim().replaceAll("\\s+","");
            if(!clean.startsWith(prefix)||!clean.matches("[0-9A-F]+")||clean.length()<4+bytes*2||clean.length()%2!=0)continue;
            int[] data=new int[bytes];
            for(int i=0;i<bytes;i++)data[i]=Integer.parseInt(clean.substring(4+i*2,6+i*2),16);
            result.add(data);
        }
        return result;
    }
    /** Union of ECU bitmaps. Additional ranges are requested only if advertised. */
    public static Set<Integer> supported(String raw,int base) {
        Set<Integer> pids=new LinkedHashSet<>();
        for(int[] data:frames(raw,base,4))
            for(int bit=0;bit<32;bit++)
                if((data[bit/8]&(0x80>>(bit%8)))!=0)pids.add(base+bit+1);
        return pids;
    }
    public static Double decode(Pid pid,String raw) {
        List<int[]> data=frames(raw,pid.id,pid.bytes);
        if(data.isEmpty())return null;
        // Headers are off. Conflicting ECU replies are ambiguous: don't invent a value.
        int[] a=data.get(0);
        for(int[] other:data)if(!java.util.Arrays.equals(a,other))return null;
        int n=a[0],word=a.length>1?n*256+a[1]:n;
        switch(pid.id){
            case 0x04: case 0x11: case 0x2F: case 0x49: return n*100.0/255;
            case 0x05: case 0x0F: case 0x46: case 0x5C: return n-40.0;
            case 0x06: case 0x07: return (n-128)*100.0/128;
            case 0x0E: return n/2.0-64;
            case 0x0C: return word/4.0;
            case 0x0D: case 0x0B: case 0x33: return (double)n;
            case 0x10: return word/100.0;
            case 0x23: return word/10.0; // 10 kPa per bit = 0.1 bar
            case 0x42: return word/1000.0;
            case 0x5E: return word/20.0;
            case 0x62: return n-125.0;
            case 0x63: return (double)word;
            default: return null;
        }
    }
    public static Map<String,Double> derived(Map<String,Double> raw) {
        Map<String,Double> out=new LinkedHashMap<>();
        for(Pid p:PIDS)if(!p.key.equals("torquePercent")&&!p.key.equals("torqueReference")&&raw.containsKey(p.key))out.put(p.key,raw.get(p.key));
        Double map=raw.get("map"),baro=raw.get("baro"),pct=raw.get("torquePercent"),ref=raw.get("torqueReference"),rpm=raw.get("rpm"),speed=raw.get("speed"),fuel=raw.get("fuelRate");
        if(map!=null&&baro!=null)out.put("boost",(map-baro)/100.0);
        if(pct!=null&&ref!=null){
            double torque=pct*ref/100.0;out.put("torque",torque);
            if(rpm!=null){
                double kw=torque*rpm*Math.PI/30000.0;
                out.put("power",kw);
                out.put("engineHp",kw*1000.0/745.699871582);
                out.put("engineCv",kw*1000.0/735.49875);
            }
        }
        if(speed!=null&&speed>3&&fuel!=null)out.put("fuelNow",fuel*100.0/speed);
        return out;
    }
    public static Set<String> sensorKeys(Set<Integer> supported) {
        Set<String> keys=new LinkedHashSet<>();
        for(Pid p:PIDS)if(supported.contains(p.id)&&!p.key.equals("torquePercent")&&!p.key.equals("torqueReference"))keys.add(p.key);
        if(supported.contains(0x0B)&&supported.contains(0x33))keys.add("boost");
        if(supported.contains(0x62)&&supported.contains(0x63)){keys.add("torque");if(supported.contains(0x0C)){keys.add("power");keys.add("engineHp");keys.add("engineCv");}}
        if(supported.contains(0x0D)&&supported.contains(0x5E))keys.add("fuelNow");
        if(supported.contains(0x0D))keys.add("distance");
        if(supported.contains(0x0D)&&supported.contains(0x5E))keys.add("fuelUsed");
        if(supported.contains(0x0D)&&supported.contains(0x5E))keys.add("fuelAvg");
        return keys;
    }
}
