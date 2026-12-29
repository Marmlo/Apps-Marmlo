package com.aatorque.stats.obd;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** SAE J1979 read-only Modes 01 and 09. ELM output with headers off, spaces on or off. */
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
        p.add(new Pid(0x01,4,"monitorStatus"));
        p.add(new Pid(0x04,1,"load")); p.add(new Pid(0x05,1,"coolant"));
        p.add(new Pid(0x06,1,"shortFuelTrim")); p.add(new Pid(0x07,1,"longFuelTrim"));
        p.add(new Pid(0x0E,1,"sparkAdvance"));
        p.add(new Pid(0x0B,1,"map")); p.add(new Pid(0x0F,1,"intake"));
        p.add(new Pid(0x10,2,"maf")); p.add(new Pid(0x11,1,"throttle"));
        p.add(new Pid(0x23,2,"fuelPressure")); p.add(new Pid(0x2F,1,"fuelLevel"));
        p.add(new Pid(0x33,1,"baro")); p.add(new Pid(0x42,2,"voltage"));
        p.add(new Pid(0x46,1,"ambient")); p.add(new Pid(0x49,1,"acceleratorD")); p.add(new Pid(0x4A,1,"acceleratorE")); p.add(new Pid(0x4B,1,"acceleratorF")); p.add(new Pid(0x5A,1,"acceleratorRelative"));
        p.add(new Pid(0x5C,1,"oil")); p.add(new Pid(0x5E,2,"fuelRate"));
        p.add(new Pid(0x62,1,"torquePercent")); p.add(new Pid(0x63,2,"torqueReference"));
        p.add(new Pid(0x08,1,"shortFuelTrimB2"));
        p.add(new Pid(0x09,1,"longFuelTrimB2"));
        p.add(new Pid(0x0A,1,"fuelPressureGauge"));
        p.add(new Pid(0x1F,2,"engineRunTime"));
        p.add(new Pid(0x21,2,"milDistance"));
        p.add(new Pid(0x22,2,"fuelRailRelative"));
        p.add(new Pid(0x2C,1,"egrCommand"));
        p.add(new Pid(0x2D,1,"egrError"));
        p.add(new Pid(0x2E,1,"evapPurge"));
        p.add(new Pid(0x30,1,"warmupsSinceClear"));
        p.add(new Pid(0x31,2,"distanceSinceClear"));
        p.add(new Pid(0x32,2,"evapPressure"));
        p.add(new Pid(0x43,2,"absoluteLoad"));
        p.add(new Pid(0x44,2,"commandedLambda"));
        p.add(new Pid(0x45,1,"relativeThrottle"));
        p.add(new Pid(0x47,1,"throttleB"));
        p.add(new Pid(0x48,1,"throttleC"));
        p.add(new Pid(0x4C,1,"commandedThrottle"));
        p.add(new Pid(0x4D,2,"milTime"));
        p.add(new Pid(0x4E,2,"timeSinceClear"));
        p.add(new Pid(0x50,1,"maxMaf"));
        p.add(new Pid(0x52,1,"ethanolPercent"));
        p.add(new Pid(0x53,2,"evapAbsolute"));
        p.add(new Pid(0x54,2,"evapPressureAlt"));
        p.add(new Pid(0x59,2,"fuelRailAbsolute"));
        p.add(new Pid(0x5B,1,"hybridBatteryRemaining"));
        p.add(new Pid(0x5D,2,"injectionTiming"));
        p.add(new Pid(0x61,1,"driverDemandTorque"));
        p.add(new Pid(0x3C,2,"catalystTemp1"));
        p.add(new Pid(0x3D,2,"catalystTemp2"));
        p.add(new Pid(0x3E,2,"catalystTemp3"));
        p.add(new Pid(0x3F,2,"catalystTemp4"));
        p.add(new Pid(0x14,2,"o2Voltage1"));
        p.add(new Pid(0x24,4,"wideO2Ratio1"));
        p.add(new Pid(0x34,4,"wideO2CurrentRatio1"));
        p.add(new Pid(0x15,2,"o2Voltage2"));
        p.add(new Pid(0x25,4,"wideO2Ratio2"));
        p.add(new Pid(0x35,4,"wideO2CurrentRatio2"));
        p.add(new Pid(0x16,2,"o2Voltage3"));
        p.add(new Pid(0x26,4,"wideO2Ratio3"));
        p.add(new Pid(0x36,4,"wideO2CurrentRatio3"));
        p.add(new Pid(0x17,2,"o2Voltage4"));
        p.add(new Pid(0x27,4,"wideO2Ratio4"));
        p.add(new Pid(0x37,4,"wideO2CurrentRatio4"));
        p.add(new Pid(0x18,2,"o2Voltage5"));
        p.add(new Pid(0x28,4,"wideO2Ratio5"));
        p.add(new Pid(0x38,4,"wideO2CurrentRatio5"));
        p.add(new Pid(0x19,2,"o2Voltage6"));
        p.add(new Pid(0x29,4,"wideO2Ratio6"));
        p.add(new Pid(0x39,4,"wideO2CurrentRatio6"));
        p.add(new Pid(0x1A,2,"o2Voltage7"));
        p.add(new Pid(0x2A,4,"wideO2Ratio7"));
        p.add(new Pid(0x3A,4,"wideO2CurrentRatio7"));
        p.add(new Pid(0x1B,2,"o2Voltage8"));
        p.add(new Pid(0x2B,4,"wideO2Ratio8"));
        p.add(new Pid(0x3B,4,"wideO2CurrentRatio8"));
        p.add(new Pid(0x55,2,"secondaryTrim551"));
        p.add(new Pid(0x56,2,"secondaryTrim561"));
        p.add(new Pid(0x57,2,"secondaryTrim572"));
        p.add(new Pid(0x58,2,"secondaryTrim582"));
        p.add(new Pid(0x68,7,"iat1"));
        p.add(new Pid(0x6D,11,"railCmdA"));
        p.add(new Pid(0x6F,3,"turboInletA"));
        p.add(new Pid(0x70,10,"boostCmdA"));
        p.add(new Pid(0x72,5,"wastegateCmdA"));
        p.add(new Pid(0x7A,7,"dpfPressure"));
        p.add(new Pid(0x7C,9,"dpfTemp1"));
        // Valid raw responses in the Qashqai scan. Keep actual gear, recommended
        // gear and mass-flow distinct from simulated gear, fuel volume and safety signals.
        p.add(new Pid(0x65,2,"recommendedGear"));
        p.add(new Pid(0x8E,1,"frictionTorquePercent"));
        p.add(new Pid(0x9D,4,"engineFuelMassRate"));
        p.add(new Pid(0x9E,2,"exhaustMassFlow"));
        p.add(new Pid(0xA4,4,"gear"));
        p.add(new Pid(0xA6,4,"odometerObd"));
        PIDS=Collections.unmodifiableList(p);
    }
    /** Poll legacy fast/slow telemetry separately from the extended diagnostic catalog. */
    public static boolean extended(Pid p) {
        return !java.util.Arrays.asList(0x0D,0x0C,0x01,0x04,0x05,0x06,0x07,0x0E,0x0B,0x0F,0x10,0x11,0x23,0x2F,0x33,0x42,0x46,0x49,0x4A,0x4B,0x5A,0x5C,0x5E,0x62,0x63).contains(p.id);
    }
    public static List<String> sensorFields(Pid p) {
        switch(p.id) {
            case 0x14: return java.util.Arrays.asList("o2Voltage1","o2Trim1");
            case 0x24: return java.util.Arrays.asList("wideO2Ratio1","wideO2Voltage1");
            case 0x34: return java.util.Arrays.asList("wideO2CurrentRatio1","wideO2Current1");
            case 0x15: return java.util.Arrays.asList("o2Voltage2","o2Trim2");
            case 0x25: return java.util.Arrays.asList("wideO2Ratio2","wideO2Voltage2");
            case 0x35: return java.util.Arrays.asList("wideO2CurrentRatio2","wideO2Current2");
            case 0x16: return java.util.Arrays.asList("o2Voltage3","o2Trim3");
            case 0x26: return java.util.Arrays.asList("wideO2Ratio3","wideO2Voltage3");
            case 0x36: return java.util.Arrays.asList("wideO2CurrentRatio3","wideO2Current3");
            case 0x17: return java.util.Arrays.asList("o2Voltage4","o2Trim4");
            case 0x27: return java.util.Arrays.asList("wideO2Ratio4","wideO2Voltage4");
            case 0x37: return java.util.Arrays.asList("wideO2CurrentRatio4","wideO2Current4");
            case 0x18: return java.util.Arrays.asList("o2Voltage5","o2Trim5");
            case 0x28: return java.util.Arrays.asList("wideO2Ratio5","wideO2Voltage5");
            case 0x38: return java.util.Arrays.asList("wideO2CurrentRatio5","wideO2Current5");
            case 0x19: return java.util.Arrays.asList("o2Voltage6","o2Trim6");
            case 0x29: return java.util.Arrays.asList("wideO2Ratio6","wideO2Voltage6");
            case 0x39: return java.util.Arrays.asList("wideO2CurrentRatio6","wideO2Current6");
            case 0x1A: return java.util.Arrays.asList("o2Voltage7","o2Trim7");
            case 0x2A: return java.util.Arrays.asList("wideO2Ratio7","wideO2Voltage7");
            case 0x3A: return java.util.Arrays.asList("wideO2CurrentRatio7","wideO2Current7");
            case 0x1B: return java.util.Arrays.asList("o2Voltage8","o2Trim8");
            case 0x2B: return java.util.Arrays.asList("wideO2Ratio8","wideO2Voltage8");
            case 0x3B: return java.util.Arrays.asList("wideO2CurrentRatio8","wideO2Current8");
            case 0x55: return java.util.Arrays.asList("secondaryTrim551","secondaryTrim553");
            case 0x56: return java.util.Arrays.asList("secondaryTrim561","secondaryTrim563");
            case 0x57: return java.util.Arrays.asList("secondaryTrim572","secondaryTrim574");
            case 0x58: return java.util.Arrays.asList("secondaryTrim582","secondaryTrim584");
            case 0x68: return java.util.Arrays.asList("iat1","iat2","iat3","iat4","iat5","iat6");
            case 0x6D: return java.util.Arrays.asList("railCmdA","railActualA","railTempA","railCmdB","railActualB","railTempB");
            case 0x6F: return java.util.Arrays.asList("turboInletA","turboInletB");
            case 0x70: return java.util.Arrays.asList("boostCmdA","boostActualA","boostCmdB","boostActualB");
            case 0x72: return java.util.Arrays.asList("wastegateCmdA","wastegateActualA","wastegateCmdB","wastegateActualB");
            case 0x7A: return java.util.Arrays.asList("dpfPressure","dpfInletPressure","dpfOutletPressure");
            case 0x7C: return java.util.Arrays.asList("dpfTemp1","dpfTemp2","dpfTemp3","dpfTemp4");
            case 0x65: return java.util.Arrays.asList("recommendedGear","ptoActive","autoTransInGear","manualTransInGear","glowPlugLamp");
            case 0x9D: return java.util.Arrays.asList("engineFuelMassRate","vehicleFuelMassRate");
            case 0xA4: return java.util.Arrays.asList("gear","gearRatio");
            default: return Collections.singletonList(p.key);
        }
    }
    private static int word(int[] a,int i) { return a[i]*256+a[i+1]; }
    private static boolean flag(int[] a,int i) { return (a[0]&(1<<i))!=0; }
    public static Map<String,Double> decodeSensors(Pid p,String raw) {
        Map<String,Double> out=new LinkedHashMap<>();
        List<String> keys=sensorFields(p);
        if(keys.size()==1) {
            Double value=decode(p,raw);
            if(value!=null)out.put(p.key,value);
            return out;
        }
        List<int[]> frames=frames(raw,p.id,p.bytes);
        if(frames.isEmpty())return out;
        int[] a=frames.get(0);
        for(int[] other:frames)if(!java.util.Arrays.equals(a,other))return out;
        switch(p.id) {
            case 0x14: { out.put(keys.get(0),a[0]/200.0); if(a[1]!=255)out.put(keys.get(1),(a[1]-128)*100.0/128); break; }
            case 0x24: { out.put(keys.get(0),word(a,0)/32768.0); out.put(keys.get(1),word(a,2)/8192.0); break; }
            case 0x34: { out.put(keys.get(0),word(a,0)/32768.0); out.put(keys.get(1),word(a,2)/256.0-128); break; }
            case 0x15: { out.put(keys.get(0),a[0]/200.0); if(a[1]!=255)out.put(keys.get(1),(a[1]-128)*100.0/128); break; }
            case 0x25: { out.put(keys.get(0),word(a,0)/32768.0); out.put(keys.get(1),word(a,2)/8192.0); break; }
            case 0x35: { out.put(keys.get(0),word(a,0)/32768.0); out.put(keys.get(1),word(a,2)/256.0-128); break; }
            case 0x16: { out.put(keys.get(0),a[0]/200.0); if(a[1]!=255)out.put(keys.get(1),(a[1]-128)*100.0/128); break; }
            case 0x26: { out.put(keys.get(0),word(a,0)/32768.0); out.put(keys.get(1),word(a,2)/8192.0); break; }
            case 0x36: { out.put(keys.get(0),word(a,0)/32768.0); out.put(keys.get(1),word(a,2)/256.0-128); break; }
            case 0x17: { out.put(keys.get(0),a[0]/200.0); if(a[1]!=255)out.put(keys.get(1),(a[1]-128)*100.0/128); break; }
            case 0x27: { out.put(keys.get(0),word(a,0)/32768.0); out.put(keys.get(1),word(a,2)/8192.0); break; }
            case 0x37: { out.put(keys.get(0),word(a,0)/32768.0); out.put(keys.get(1),word(a,2)/256.0-128); break; }
            case 0x18: { out.put(keys.get(0),a[0]/200.0); if(a[1]!=255)out.put(keys.get(1),(a[1]-128)*100.0/128); break; }
            case 0x28: { out.put(keys.get(0),word(a,0)/32768.0); out.put(keys.get(1),word(a,2)/8192.0); break; }
            case 0x38: { out.put(keys.get(0),word(a,0)/32768.0); out.put(keys.get(1),word(a,2)/256.0-128); break; }
            case 0x19: { out.put(keys.get(0),a[0]/200.0); if(a[1]!=255)out.put(keys.get(1),(a[1]-128)*100.0/128); break; }
            case 0x29: { out.put(keys.get(0),word(a,0)/32768.0); out.put(keys.get(1),word(a,2)/8192.0); break; }
            case 0x39: { out.put(keys.get(0),word(a,0)/32768.0); out.put(keys.get(1),word(a,2)/256.0-128); break; }
            case 0x1A: { out.put(keys.get(0),a[0]/200.0); if(a[1]!=255)out.put(keys.get(1),(a[1]-128)*100.0/128); break; }
            case 0x2A: { out.put(keys.get(0),word(a,0)/32768.0); out.put(keys.get(1),word(a,2)/8192.0); break; }
            case 0x3A: { out.put(keys.get(0),word(a,0)/32768.0); out.put(keys.get(1),word(a,2)/256.0-128); break; }
            case 0x1B: { out.put(keys.get(0),a[0]/200.0); if(a[1]!=255)out.put(keys.get(1),(a[1]-128)*100.0/128); break; }
            case 0x2B: { out.put(keys.get(0),word(a,0)/32768.0); out.put(keys.get(1),word(a,2)/8192.0); break; }
            case 0x3B: { out.put(keys.get(0),word(a,0)/32768.0); out.put(keys.get(1),word(a,2)/256.0-128); break; }
            case 0x55: { for(int i=0;i<2;i++)if(a[i]!=255)out.put(keys.get(i),(a[i]-128)*100.0/128); break; }
            case 0x56: { for(int i=0;i<2;i++)if(a[i]!=255)out.put(keys.get(i),(a[i]-128)*100.0/128); break; }
            case 0x57: { for(int i=0;i<2;i++)if(a[i]!=255)out.put(keys.get(i),(a[i]-128)*100.0/128); break; }
            case 0x58: { for(int i=0;i<2;i++)if(a[i]!=255)out.put(keys.get(i),(a[i]-128)*100.0/128); break; }
            case 0x68: { for(int i=0;i<6;i++)if(flag(a,i))out.put(keys.get(i),a[i+1]-40.0); break; }
            case 0x6D: { int[] offsets={1,3,5,6,8,10}; for(int i=0;i<6;i++)if(flag(a,i))out.put(keys.get(i),i%3==2?a[offsets[i]]-40.0:word(a,offsets[i])/10.0); break; }
            case 0x6F: { for(int i=0;i<2;i++)if(flag(a,i)!=flag(a,i+2))out.put(keys.get(i),a[i+1]*(flag(a,i+2)?8.0:1.0)); break; }
            case 0x70: { int[] bits={0,1,3,4}; for(int i=0;i<4;i++)if(flag(a,bits[i]))out.put(keys.get(i),word(a,1+2*i)/32.0); break; }
            case 0x72: { for(int i=0;i<4;i++)if(flag(a,i))out.put(keys.get(i),a[i+1]*100.0/255); break; }
            case 0x7A: { for(int i=0;i<3;i++)if(flag(a,i))out.put(keys.get(i),(i==0?(short)word(a,1+2*i):word(a,1+2*i))/100.0); break; }
            case 0x7C: { for(int i=0;i<4;i++)if(flag(a,i))out.put(keys.get(i),word(a,1+2*i)/10.0-40); break; }
            case 0x65: {
                if(flag(a,4))out.put("recommendedGear",(double)(a[1]>>>4));
                for(int bit=0;bit<4;bit++)if(flag(a,bit))out.put(keys.get(bit+1),(double)((a[1]>>>bit)&1));
                break;
            }
            case 0x9D: {
                out.put("engineFuelMassRate",word(a,0)/50.0);
                out.put("vehicleFuelMassRate",word(a,2)/50.0);
                break;
            }
            case 0xA4: {
                // Flag A0 enables gear code, A1 enables measured ratio. Gear code 1
                // can also mean reverse; do not infer direction or parking status.
                if(flag(a,0))out.put("gear",(double)(a[1]>>>4));
                if(flag(a,1))out.put("gearRatio",word(a,2)/1000.0);
                break;
            }
            default: break;
        }
        return out;
    }
    public static String command(int pid) {
        return String.format(Locale.US,"01%02X",pid);
    }
    /** Preserve complete positive responses; assemble ELM numbered multiline payloads
     * only when their declared byte count and sequence agree. */
    public static List<String> rawFrames(String raw,int pid) {
        List<String> result=new ArrayList<>();
        if(raw==null)return result;
        String prefix=String.format(Locale.US,"41%02X",pid);
        int length=-1,index=0; StringBuilder payload=new StringBuilder();
        for(String line:raw.toUpperCase(Locale.US).split("[\\r\\n>]+")) {
            String clean=line.trim().replaceAll("\\s+","");
            if(clean.matches("[0-9A-F]{3}")) {
                length=Integer.parseInt(clean,16); index=0; payload.setLength(0); continue;
            }
            if(clean.matches("[0-9A-F]{1,2}:[0-9A-F]+")) {
                int colon=clean.indexOf(':');
                if(length<3||length>66||Integer.parseInt(clean.substring(0,colon),16)!=index++||(clean.length()-colon-1)%2!=0){length=-1;continue;}
                payload.append(clean.substring(colon+1));
                if(payload.length()==length*2) {
                    if(payload.toString().startsWith(prefix))result.add(payload.toString());
                    length=-1;
                }else if(payload.length()>length*2)length=-1;
                continue;
            }
            length=-1;
            if(clean.startsWith(prefix)&&clean.matches("[0-9A-F]{6,132}")&&clean.length()%2==0)result.add(clean);
        }
        return result;
    }
    /** Ignore echoes, status lines, incomplete frames and negative responses. */
    public static List<int[]> frames(String raw,int pid,int bytes) {
        List<int[]> result=new ArrayList<>();
        if(bytes<1||bytes>64)return result;
        for(String clean:rawFrames(raw,pid)) {
            if(clean.length()<4+bytes*2)continue;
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
                if(base+bit+1<=255&&(data[bit/8]&(0x80>>(bit%8)))!=0)pids.add(base+bit+1);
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
            case 0x04: case 0x11: case 0x2F: case 0x49: case 0x4A: case 0x4B: case 0x5A: return n*100.0/255;
            case 0x05: case 0x0F: case 0x46: case 0x5C: return n-40.0;
            case 0x06: case 0x07: return (n-128)*100.0/128;
            case 0x0E: return n/2.0-64;
            case 0x0C: return word/4.0;
            case 0x01: case 0x51: case 0x0D: case 0x0B: case 0x33: return (double)n;
            case 0x10: return word/100.0;
            case 0x23: return word/10.0; // 10 kPa per bit = 0.1 bar
            case 0x42: return word/1000.0;
            case 0x5E: return word/20.0;
            case 0x62: return n-125.0;
            case 0x63: return (double)word;
            case 0x08: return (n-128)*100.0/128;
            case 0x09: return (n-128)*100.0/128;
            case 0x0A: return n*3.0;
            case 0x1F: return (double)word;
            case 0x21: return (double)word;
            case 0x22: return word*.079;
            case 0x2C: return n*100.0/255;
            case 0x2D: return (n-128)*100.0/128;
            case 0x2E: return n*100.0/255;
            case 0x30: return (double)n;
            case 0x31: return (double)word;
            case 0x32: return ((short)word)/4.0;
            case 0x43: return word*100.0/255;
            case 0x44: return word/32768.0;
            case 0x45: return n*100.0/255;
            case 0x47: return n*100.0/255;
            case 0x48: return n*100.0/255;
            case 0x4C: return n*100.0/255;
            case 0x4D: return (double)word;
            case 0x4E: return (double)word;
            case 0x50: return n*10.0;
            case 0x52: return n*100.0/255;
            case 0x53: return word*.005;
            case 0x54: return word-32767.0;
            case 0x59: return word/10.0;
            case 0x5B: return n*100.0/255;
            case 0x5D: return word/128.0-210;
            case 0x61: return n-125.0;
            case 0x8E: return n-125.0;
            case 0x9E: return word/5.0; // kg/h (0.2 per bit)
            case 0xA6: return (a[0]*16777216L+a[1]*65536L+a[2]*256L+a[3])/10.0;
            case 0x3C: return word/10.0-40;
            case 0x3D: return word/10.0-40;
            case 0x3E: return word/10.0-40;
            case 0x3F: return word/10.0-40;
            default: return null;
        }
    }
    /**
     * Select only genuine, freshly decoded pedal channels. Absolute channels can
     * have a nonzero resting value. A span >=2 percentage points is evidence
     * of meaningful variation, not evidence of full travel or a calibration.
     * Keep an already responsive source stable; never use throttle or torque as pedal position.
     */
    public static String selectPedalChannel(String previous, Map<String,Double> fresh, Map<String,Double> spans) {
        String[] channels={"acceleratorRelative","acceleratorD","acceleratorE","acceleratorF"};
        if(fresh.containsKey(channels[0]))return channels[0];
        if(previous!=null&&fresh.containsKey(previous)&&spans.getOrDefault(previous,0.0)>=2.0)return previous;
        for(String channel:channels)if(fresh.containsKey(channel)&&spans.getOrDefault(channel,0.0)>=2.0)return channel;
        // Hold the previous channel while it is fresh; don't switch on noise.
        if(previous!=null&&fresh.containsKey(previous))return previous;
        for(String channel:channels)if(fresh.containsKey(channel))return channel;
        return null;
    }
    public static Map<String,Double> derived(Map<String,Double> raw) {
        Map<String,Double> out=new LinkedHashMap<>();
        for(Pid p:PIDS)for(String key:sensorFields(p))if(!key.equals("monitorStatus")&&raw.containsKey(key))out.put(key,raw.get(key));
        Double status=raw.get("monitorStatus");
        if(status!=null&&Double.isFinite(status)&&status>=0&&status<=255&&status==Math.floor(status)){
            int a=status.intValue();
            out.put("milStatus",(a&0x80)!=0?1.0:0.0);
            out.put("dtcCount",(double)(a&0x7F));
        }
        for(String key:new String[]{"acceleratorRelative","acceleratorD","acceleratorE","acceleratorF"})if(raw.containsKey(key)){out.put("accelerator",raw.get(key));break;}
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
        for(Pid p:PIDS)if(supported.contains(p.id))for(String key:sensorFields(p))if(!key.equals("monitorStatus")){keys.add(key);if(key.startsWith("accelerator"))keys.add("accelerator");}
        if(supported.contains(0x01)){keys.add("milStatus");keys.add("dtcCount");}
        if(supported.contains(0x0B)&&supported.contains(0x33))keys.add("boost");
        if(supported.contains(0x62)&&supported.contains(0x63)){keys.add("torque");if(supported.contains(0x0C)){keys.add("power");keys.add("engineHp");keys.add("engineCv");}}
        if(supported.contains(0x0D)&&supported.contains(0x5E))keys.add("fuelNow");
        if(supported.contains(0x0D)){keys.add("distance");keys.add("tripMinutes");keys.add("tripMovingMinutes");keys.add("tripAvgSpeed");keys.add("tripMaxSpeed");}
        if(supported.contains(0x0D)&&supported.contains(0x5E))keys.add("fuelUsed");
        if(supported.contains(0x0D)&&supported.contains(0x5E))keys.add("fuelAvg");
        return keys;
    }

    /** Mode 09 supported information types (headers off). */
    public static Set<Integer> vehicleInfoSupported(String raw) {
        Set<Integer> out=new LinkedHashSet<>();
        if(raw==null)return out;
        for(String line:raw.toUpperCase(Locale.US).split("[\\r\\n>]+")){
            String s=line.replaceAll("\\s+","");
            if(!s.matches("4900[0-9A-F]{8}"))continue;
            long bits=Long.parseLong(s.substring(4),16);
            for(int i=1;i<=32;i++)if((bits&(1L<<(32-i)))!=0)out.add(i);
        }
        return out;
    }
    /** Accept one unambiguous ASCII result; reject interleaved/incomplete replies. */
    public static String vehicleInfoText(String raw,int pid) {
        if(raw==null||!(pid==2||pid==4||pid==10))return null;
        String prefix=String.format(Locale.US,"49%02X",pid);
        List<String> rows=new ArrayList<>();
        for(String line:raw.toUpperCase(Locale.US).split("[\\r\\n>]+")){
            String s=line.trim().replaceAll("\\s+","");
            if(s.matches("[0-9A-F]{1,3}:[0-9A-F]+")||s.startsWith(prefix))rows.add(s);
        }
        if(rows.isEmpty())return null;
        String hex="";
        if(rows.get(0).startsWith("0:")){
            for(int i=0;i<rows.size();i++){
                String tag=Integer.toHexString(i).toUpperCase(Locale.US)+":";
                if(!rows.get(i).startsWith(tag))return null;
                hex+=rows.get(i).substring(tag.length());
            }
            if(!hex.startsWith(prefix+"01"))return null;
            hex=hex.substring(6);
        }else if(rows.size()==1){
            if(!rows.get(0).startsWith(prefix+"01"))return null;
            hex=rows.get(0).substring(6);
        }else{
            for(int i=0;i<rows.size();i++){
                String tag=prefix+String.format(Locale.US,"%02X",i+1);
                if(!rows.get(i).startsWith(tag))return null;
                hex+=rows.get(i).substring(6);
            }
        }
        if(hex.length()%2!=0||!hex.matches("[0-9A-F]+")||hex.length()>200)return null;
        StringBuilder text=new StringBuilder();
        for(int i=0;i<hex.length();i+=2){
            int n=Integer.parseInt(hex.substring(i,i+2),16);
            if(n==0||n==255)continue;
            if(n<32||n>126)return null;
            text.append((char)n);
        }
        String v=text.toString().trim();
        if(pid==2)return v.matches("[A-HJ-NPR-Z0-9]{17}")&&!v.matches("0+")?v:null;
        return !v.isEmpty()&&v.length()<=(pid==4?16:20)?v:null;
    }
    public static String vehicleFuel(String raw) {
        Double code=decode(new Pid(0x51,1,"fuelType"),raw);
        if(code==null)return null;
        switch(code.intValue()){
            case 1:return "Gasolina";
            case 2:return "Metanol";
            case 3:return "Etanol";
            case 4:return "Diesel";
            case 5:return "GPL";
            case 6:return "GNC";
            case 7:return "Propano";
            case 8:return "Elétrico";
            case 17:return "Híbrido a gasolina";
            case 18:return "Híbrido a etanol";
            case 19:return "Híbrido diesel";
            case 20:return "Híbrido elétrico";
            case 21:return "Híbrido (combustível e eletricidade)";
            case 22:return "Híbrido · regeneração";
            case 23:return "Bi-fuel · diesel";
            default:return null;
        }
    }
}
