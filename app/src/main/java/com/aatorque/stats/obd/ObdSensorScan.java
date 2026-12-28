package com.aatorque.stats.obd;

import java.util.*;

/** A bounded read-only Mode 01 inventory. No ECU addresses or Mode 09 data. */
public final class ObdSensorScan {
    private final Set<Integer> advertised = new TreeSet<>();
    private final Set<Integer> pending = new TreeSet<>();
    private final Map<Integer, Entry> entries = new TreeMap<>();
    private String state = "scanning";
    private final long started;
    private final boolean allBitmapsDiscovered;
    private static String hex(int pid) { return String.format(Locale.US, "%02X", pid); }

    private static final class Entry {
        int attempts, valid, conflicting, noReply, invalid;
        String status = "not-tested";
        Double min, max, last;
        Map<String,Double> decodedSensors=Collections.emptyMap();
        final Set<String> examples = new LinkedHashSet<>();
        final Set<String> adapterStatuses = new LinkedHashSet<>();
    }

    public ObdSensorScan(Set<Integer> supported, long started) {
        this(supported,started,false);
    }
    public ObdSensorScan(Set<Integer> supported,long started,boolean allBitmapsDiscovered) {
        this.started=started;this.allBitmapsDiscovered=allBitmapsDiscovered;
        addSupported(supported);
    }

    private void addSupported(Set<Integer> supported) {
        for (int pid : supported) {
            if (pid <= 0 || pid > 255 || !advertised.add(pid)) continue;
            entries.put(pid, new Entry());
            // The first four bitmaps have already been read during normal discovery.
            if ((allBitmapsDiscovered || pid < 0x80) && pid % 0x20 == 0) { entries.get(pid).status = "discovery-bitmap"; continue; }
            pending.add(pid);
        }
    }

    public boolean running() { return state.equals("scanning"); }
    public String state() { return state; }
    public void finish(String reason) { if (running()) state = reason; }
    public Integer nextPid() { return running() && !pending.isEmpty() ? pending.iterator().next() : null; }

    /** Normal polls satisfy the corresponding scan entries without sending extra commands. */
    public void record(int pid, String reply) {
        Entry e = entries.get(pid);
        if (!running() || e == null) return;
        pending.remove(pid);
        e.attempts++;
        Set<String> frames = new LinkedHashSet<>(ObdProtocol.rawFrames(reply,pid));
        if (reply != null) for (String line : reply.toUpperCase(Locale.US).split("[\\r\\n>]+")) {
            String clean = line.trim().replaceAll("\\s+", "");
            if (clean.matches("NODATA|STOPPED|CANERROR|BUSERROR|BUFFERFULL|UNABLETOCONNECT|ERROR|\\?")) e.adapterStatuses.add(clean);
            if (clean.matches("7F01[0-9A-F]{2}")) e.adapterStatuses.add(clean);
        }
        for (String frame : frames) if (e.examples.size() < 5) e.examples.add(frame);
        ObdProtocol.Pid known = null;
        for (ObdProtocol.Pid p : ObdProtocol.PIDS) if (p.id == pid) { known = p; break; }
        Map<String,Double> decoded=known==null?Collections.emptyMap():ObdProtocol.decodeSensors(known,reply);
        if (!decoded.isEmpty()) {
            e.valid++; e.status = "decoded";
            e.decodedSensors=pid==1?ObdProtocol.derived(decoded):decoded;
            Double value=decoded.get(known.key);
            if(value!=null){
                e.last = value;
                e.min = e.min == null ? value : Math.min(e.min, value);
                e.max = e.max == null ? value : Math.max(e.max, value);
            }
        } else if (frames.size() > 1) {
            e.conflicting++; e.status = "multiple-replies";
        } else if (!frames.isEmpty() && (known == null || !ObdProtocol.frames(reply,pid,known.bytes).isEmpty())) {
            e.valid++; e.status = "raw-only";
        } else if (!frames.isEmpty()) {
            e.invalid++; e.status = "invalid";
        } else {
            e.noReply++; e.status = "no-valid-reply";
        }
        // Only follow an explicitly advertised continuation bitmap, never blind requests.
        if (!allBitmapsDiscovered && pid >= 0x80 && pid % 0x20 == 0) addSupported(ObdProtocol.supported(reply, pid));
        if (running() && pending.isEmpty()) finish("complete");
    }

    public Map<String,Object> snapshot(long now) {
        Map<String,Object> out = new LinkedHashMap<>();
        out.put("schema", 1); out.put("mode", "01"); out.put("state", state);
        out.put("started", started); out.put("updated", now);
        List<String> all = new ArrayList<>();
        List<Map<String,Object>> rows = new ArrayList<>();
        int tested = 0, readable = 0;
        for (int pid : advertised) {
            all.add(hex(pid));
            Entry e = entries.get(pid);
            if (e.attempts > 0) tested++;
            if (e.valid > 0) readable++;
            Map<String,Object> row = new LinkedHashMap<>();
            row.put("pid", hex(pid));
            row.put("status", e.status);
            for (ObdProtocol.Pid p : ObdProtocol.PIDS) if (p.id == pid) { row.put("sensorKey",p.key); break; }
            row.put("attempts", e.attempts); row.put("valid", e.valid);
            row.put("multipleReplies", e.conflicting); row.put("noValidReply", e.noReply); row.put("invalid", e.invalid);
            if (e.last != null) { row.put("last", e.last); row.put("min", e.min); row.put("max", e.max);  }
            if(!e.decodedSensors.isEmpty())row.put("decodedSensors",e.decodedSensors);
            row.put("examples", new ArrayList<>(e.examples)); row.put("adapterStatuses",new ArrayList<>(e.adapterStatuses)); rows.add(row);
        }
        out.put("advertised", all); out.put("tested", tested); out.put("readable", readable);
        out.put("remaining", pending.size()); out.put("entries", rows);
        return out;
    }
}
