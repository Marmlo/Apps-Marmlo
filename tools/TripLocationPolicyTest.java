import com.aatorque.stats.obd.TripLocationPolicy;
public class TripLocationPolicyTest {
    private static void check(boolean v,String m){if(!v)throw new AssertionError(m);}
    private static TripLocationPolicy.Fix fix(long elapsed){return new TripLocationPolicy.Fix(38.7,-9.2,20,1_000_000+elapsed,elapsed);}
    public static void main(String[] args) {
        TripLocationPolicy p=new TripLocationPolicy(20_000);
        p.observe(fix(1000),20_000,20);
        check(p.start()==null&&p.end()==null,"stale fix rejected");
        p.observe(fix(21_000),21_000,20);
        check(p.start().elapsed==21_000 && p.end().elapsed==21_000,"departure and first endpoint");
        p.observe(fix(45_000),45_000,60);
        check(p.start().elapsed==21_000&&p.end().elapsed==45_000&&!p.confirmed(),"no stored path, preserve departure");
        p.observe(fix(47_000),47_000,0);
        check(p.confirmed()&&p.end().elapsed==47_000,"observed stop");
        p.observe(fix(80_000),80_000,0);
        check(p.end().elapsed==47_000,"do not follow phone after prolonged stop");
        p.observe(null,81_000,20);
        check(!p.confirmed(),"movement invalidates confirmed stop even without GPS");
        p.observe(fix(82_000),82_000,20);
        check(p.end().elapsed==82_000,"new endpoint on renewed movement");
        TripLocationPolicy late=new TripLocationPolicy(1000);
        late.observe(fix(30_000),30_000,20);
        check(late.start()==null&&late.end()!=null,"late GPS does not invent departure");
        check(!TripLocationPolicy.valid(new TripLocationPolicy.Fix(100,0,20,10,10),10),"reject invalid latitude");
        check(!TripLocationPolicy.valid(new TripLocationPolicy.Fix(0,0,2000,10,10),10),"reject excessive uncertainty");
        TripLocationPolicy.Route route=new TripLocationPolicy.Route(20_000);
        route.observe(fix(19_000),20_000);
        route.observe(fix(20_000),20_000);
        route.observe(fix(20_250),20_250);
        route.observe(fix(20_250),20_250);
        check(route.snapshot().size()==2,"first and latest real fixes, duplicate ignored");
        route.observe(new TripLocationPolicy.Fix(38,-9,151,1_021_000,21_000),21_000);
        check(route.snapshot().get(1).elapsed==20_250,"poor accuracy rejected");
        TripLocationPolicy.Route dense=new TripLocationPolicy.Route(20_000);
        for(long tick=20_000;tick<=21_000;tick+=200)dense.observe(fix(tick),tick);
        check(dense.snapshot().size()==6,"retains real 5 Hz GPS fixes");
        for(long tick=21_000;tick<=3_000_000;tick+=200)route.observe(fix(tick),tick);
        var points=route.snapshot();
        check(points.size()<=TripLocationPolicy.Route.MAX_POINTS,"storage bounded");
        check(points.get(0).elapsed==20_000 && points.get(points.size()-1).elapsed==3_000_000,"departure and latest retained");
        for(int i=1;i<points.size();i++)check(points.get(i).elapsed>points.get(i-1).elapsed,"ordered real timestamps");
        route.observe(fix(3_100_000),3_000_000);
        check(route.snapshot().get(route.snapshot().size()-1).elapsed==3_000_000,"future fix rejected");
        System.out.println("17 Trip location and route assertions passed");
    }
}
