package com.project.rampway.stowage;

import java.util.List;

/** 손계산 가능한 중량·모멘트 및 구간 경계 검사. */
public final class V65Formula {
    private static int checks;
    private static void near(double actual,double expected,double tolerance,String label) {
        checks++; if(!Double.isFinite(actual)||Math.abs(actual-expected)>tolerance)
            throw new AssertionError(label+" actual="+actual+" expected="+expected);
    }
    private static void check(boolean value,String label){checks++;if(!value)throw new AssertionError(label);}
    private static StowageEngine.Placement vehicle(long id,double kg,double x,double z,int board,int exit) {
        var v=new StowageEngine.Vehicle(id,VehicleType.MEDIUM,PriorityType.GENERAL,4000,1800,1400,kg,board,exit);
        return new StowageEngine.Placement(v,0,x,z,1);
    }
    private static MassWeightedBalanceEvaluator.Voyage eval(StowageEngine.Deck d,double ref,List<StowageEngine.Placement> ps,Integer...stops){
        return MassWeightedBalanceEvaluator.evaluate(d,ps,ref,List.of(stops));
    }
    public static void main(String[] args) {
        var deck=V63Tests.deck(1);double target=BalancePolicy.targetZ(deck),ref=175277;
        var center=eval(deck,ref,List.of(vehicle(1,1000,0,target,0,1)),0).segments().getFirst();
        near(center.centerScore(),0,1e-15,"target E");near(center.weightedScore(),0,1e-15,"target Ew");
        var empty=eval(deck,ref,List.of(),0).segments().getFirst();
        near(empty.weightedScore(),0,0,"empty score");near(empty.mxKgM(),0,0,"empty moment");check(Double.isNaN(empty.gxMm()),"empty center undefined");
        var one=eval(deck,ref,List.of(vehicle(1,1000,3000,target,0,1)),0).segments().getFirst();
        var thirty=eval(deck,ref,List.of(vehicle(1,30000,3000,target,0,1)),0).segments().getFirst();
        near(one.centerScore(),thirty.centerScore(),1e-15,"equal E");near(thirty.weightedScore()/one.weightedScore(),30,1e-12,"30 times Ew");near(thirty.mxKgM()/one.mxKgM(),30,1e-12,"30 times moment");
        var huge=eval(deck,ref,List.of(vehicle(1,100000,0,target+2000,0,1)),0).segments().getFirst();
        var small=eval(deck,ref,List.of(vehicle(1,5000,0,target+8000,0,1)),0).segments().getFirst();
        near(huge.mzKgM(),200000,1e-9,"100t moment");near(small.mzKgM(),40000,1e-9,"5t moment");
        check(huge.centerScore()<small.centerScore()&&huge.weightedScore()>small.weightedScore(),"ranking reversal");
        near(huge.weightedScore()/small.weightedScore(),5,1e-12,"moment ratio");
        var same=List.of(vehicle(1,10000,3000,target+2000,0,3));
        var cap80=eval(V63Tests.deck(.8),ref,same,0).segments().getFirst();
        var cap100=eval(deck,ref,same,0).segments().getFirst();
        near(cap80.weightedScore(),cap100.weightedScore(),1e-15,"fixed reference vs cap");
        near(cap100.weightedScore(),cap100.centerScore()*cap100.weightRatio(),1e-15,"E times weight ratio");
        near(cap100.weightedX(),cap100.mxKgM()/(ref*6.0875),1e-15,"moment normalized X");
        near(cap100.weightedZ(),cap100.mzKgM()/(ref*16.335),1e-15,"moment normalized Z");
        var full=eval(deck,ref,List.of(vehicle(1,ref,3000,target+2000,0,1)),0).segments().getFirst();
        near(full.weightedScore(),full.centerScore(),1e-15,"full reference Ew equals E");check(cap100.weightedScore()<=cap100.centerScore(),"bounded weight");
        var reflected=eval(deck,ref,List.of(vehicle(1,10000,-3000,target-2000,0,1)),0).segments().getFirst();
        near(reflected.weightedScore(),cap100.weightedScore(),1e-15,"reflection");near(reflected.weightedX(),-cap100.weightedX(),1e-15,"signed X");near(reflected.weightedZ(),-cap100.weightedZ(),1e-15,"signed Z");
        var cancel=eval(deck,ref,List.of(vehicle(1,1000,3000,target+2000,0,1),vehicle(2,1000,-3000,target-2000,0,1)),0).segments().getFirst();near(cancel.weightedScore(),0,1e-15,"symmetric cancellation");
        var journey=eval(deck,ref,List.of(vehicle(1,1000,2000,target,0,1),vehicle(2,5000,0,target+3000,2,3)),0,1,2);
        check(journey.segments().get(1).activeCount()==0,"middle empty");check(journey.segments().get(2).weightKg()==5000,"new loading");
        near(journey.weightedMean(),(journey.segments().get(0).weightedScore()+journey.segments().get(2).weightedScore())/3,1e-15,"empty included in mean");
        var split=List.of(vehicle(11,1000,4000,target,0,1),vehicle(12,1000,0,target+8000,0,2));
        var splitPlan=new DynamicPlanner.Plan(deck,new StowageEngine.Result(split,List.of(),2000,4000));
        var splitMetrics=MassWeightedBalanceEvaluator.evaluate(splitPlan,ref,0);
        check(splitMetrics.segments().size()==2,"final unloaded stop excluded");
        double firstWeighted=Math.hypot(4000/(ref*6.0875),8000/(ref*16.335));
        double secondWeighted=8000/(ref*16.335);
        near(splitMetrics.weightedMax(),Math.max(firstWeighted,secondWeighted),1e-15,"same-segment weighted max");
        near(splitMetrics.weightedMean(),(firstWeighted+secondWeighted)/2,1e-15,"weighted mean");
        for(double invalid:new double[]{0,-1,Double.NaN,Double.POSITIVE_INFINITY,Double.MAX_VALUE}){try{eval(deck,invalid,same,0);throw new AssertionError("invalid reference accepted");}catch(IllegalArgumentException expected){checks++;}}
        try{eval(deck,ref,List.of(new StowageEngine.Placement(same.getFirst().vehicle(),0,Double.NaN,target,1)),0);throw new AssertionError("NaN accepted");}catch(IllegalArgumentException expected){checks++;}
        try{eval(deck,ref,same,0,0);throw new AssertionError("duplicate stops accepted");}catch(IllegalArgumentException expected){checks++;}
        System.out.println("PASS V65 formula assertions="+checks);
    }
}
