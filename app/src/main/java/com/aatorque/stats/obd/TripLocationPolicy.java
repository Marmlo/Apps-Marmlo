package com.aatorque.stats.obd;

/** Endpoint selection using monotonic timestamps and real, fresh OBD speed observations. */
public final class TripLocationPolicy {
    public static final long MAX_AGE_MS = 15_000L;
    private static final long STOP_WINDOW_MS = 12_000L;
    public static final double MAX_ACCURACY_METRES = 1500;

    public static final class Fix {
        public final double latitude, longitude, accuracy;
        public final long timestamp, elapsed;
        public Fix(double latitude, double longitude, double accuracy, long timestamp, long elapsed) {
            this.latitude=latitude; this.longitude=longitude; this.accuracy=accuracy;
            this.timestamp=timestamp; this.elapsed=elapsed;
        }
    }

    public static boolean valid(Fix fix, long now) {
        return fix!=null && Double.isFinite(fix.latitude) && Math.abs(fix.latitude)<=90
            && Double.isFinite(fix.longitude) && Math.abs(fix.longitude)<=180
            && Double.isFinite(fix.accuracy) && fix.accuracy>0 && fix.accuracy<=MAX_ACCURACY_METRES
            && fix.timestamp>0 && fix.elapsed>=0 && now>=fix.elapsed && now-fix.elapsed<=MAX_AGE_MS;
    }

    /** Actual GPS fixes only. Bound storage and keep the beginning and most recent point. */
    public static final class Route {
        public static final int MAX_POINTS = 1200;
        private final long started;
        private final java.util.ArrayList<Fix> points = new java.util.ArrayList<>();
        private long interval = 1000;
        private Fix last;
        public Route(long started) { this.started=started; }
        public void observe(Fix fix, long now) {
            if (!valid(fix, now) || fix.accuracy>150 || fix.elapsed<started ||
                (last!=null && (fix.elapsed<=last.elapsed || fix.timestamp<=last.timestamp))) return;
            last=fix;
            if (points.isEmpty() || fix.elapsed-points.get(points.size()-1).elapsed>=interval) {
                points.add(fix);
                if (points.size()>=MAX_POINTS) {
                    for (int i=points.size()-2;i>0;i--) if (i%2!=0) points.remove(i);
                    interval*=2;
                }
            }
        }
        public java.util.List<Fix> snapshot() {
            java.util.ArrayList<Fix> copy=new java.util.ArrayList<>(points);
            if(last!=null && (copy.isEmpty() || copy.get(copy.size()-1)!=last)) copy.add(last);
            return copy;
        }
    }

    private final long started;
    private Fix start, end;
    private long lastMoving=-1;
    private boolean confirmed=false;
    public TripLocationPolicy(long started) { this.started=started; }

    public void observe(Fix fix, long now, double speed) {
        if (!Double.isFinite(speed) || speed<0 || now<started) return;
        boolean fresh=valid(fix, now);
        // Never retroactively invent a point after the departure window.
        if (start==null && fresh && now-started<=MAX_AGE_MS
            && Math.abs(fix.elapsed-started)<=MAX_AGE_MS) start=fix;
        if (speed>0) {
            lastMoving=now; confirmed=false;
            if (fresh && (end==null || fix.elapsed>=end.elapsed)) end=fix;
        } else if (lastMoving>=0 && now-lastMoving<=STOP_WINDOW_MS && fresh
                   && now-fix.elapsed<=5000L && fix.elapsed>=lastMoving-5000L
                   && (end==null || fix.elapsed>=end.elapsed)) {
            end=fix; confirmed=true;
        }
    }

    public Fix start() { return start; }
    public Fix end() { return end; }
    public boolean confirmed() { return confirmed && end!=null; }
}
