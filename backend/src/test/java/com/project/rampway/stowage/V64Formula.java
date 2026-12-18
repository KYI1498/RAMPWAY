package com.project.rampway.stowage;
import java.util.List;
/** 손계산 가능한 구간과 반복 재현성 검사. */
public final class V64Formula {
    private static void near(double actual,double expected,String label) {
        if(Math.abs(actual-expected)>1e-10) throw new AssertionError(label+" actual="+actual+" expected="+expected);
    }
    public static void main(String[] args) {
        var deck=V63Tests.deck(1);
        var a=V63Tests.vehicle(7000,1,0,0,1);
        var b=V63Tests.vehicle(7001,1,0,0,2);
        var first=new StowageEngine.Placement(a,0,4000,22335,1);
        var second=new StowageEngine.Placement(b,0,0,30335,2);
        var placements=List.of(first,second);
        double mx=placements.stream().mapToDouble(StowageEngine::moment).sum();
        var plan=new DynamicPlanner.Plan(deck,new StowageEngine.Result(placements,List.of(),a.kg()+b.kg(),mx));
        var m=BalanceEvaluator.evaluate(plan);
        double departure=Math.hypot(2000/6087.5,4000/16335.0);
        double after=Math.hypot(0,8000/16335.0);
        near(m.voyageBalanceScore(),Math.max(departure,after),"max same segment");
        near(m.meanBalanceScore(),(departure+after)/2,"mean nonempty segments");
        if(Math.hypot(m.normalizedWorst(),m.normalizedLongitudinal())<=m.voyageBalanceScore())
            throw new AssertionError("separate axis maxima should differ");
        var empty=new DynamicPlanner.Plan(deck,new StowageEngine.Result(List.of(),List.of(),0,0));
        near(BalanceEvaluator.evaluate(empty).voyageBalanceScore(),0,"empty");
        var planner=new AdaptiveStowagePlanner();
        var input=V63Tests.fixed9(0);
        var x=planner.initial(deck,0,input,PlacementStrategy.AUTO,true,null);
        var y=planner.initial(deck,0,input,PlacementStrategy.AUTO,true,null);
        if(!x.plan().equals(y.plan()) || x.selected()!=y.selected() || !x.demand().equals(y.demand()))
            throw new AssertionError("AUTO repeat is not deterministic");
        try {
            planner.initial(V63Tests.deck(.01), 0, List.of(V63Tests.vehicle(9000, 7, 0, 0, 4)),
                    PlacementStrategy.CAPACITY_FIRST, true, null);
            throw new AssertionError("impossible fixed set accepted");
        } catch (IllegalStateException expected) {
            if (!expected.getMessage().contains("WEIGHT_LIMIT")
                    || !expected.getMessage().contains("limitReached=false")) {
                throw new AssertionError("missing failure details: " + expected.getMessage());
            }
        }
        System.out.println("PASS hand-computed segment max/mean, empty, AUTO repeat and fixed-set failure reason");
    }
}
