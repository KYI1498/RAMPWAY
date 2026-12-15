package com.project.rampway.stowage;
/** Admission count first to prevent empty-deck optimum; balance before unloading distance. */
public final class PlanComparator {
    public static boolean better(DynamicPlanner.Plan a,DynamicPlanner.Plan b){
        int count=Integer.compare(a.result().placements().size(),b.result().placements().size());
        if(count!=0)return count>0;
        var x=BalanceEvaluator.evaluate(a);var y=BalanceEvaluator.evaluate(b);
        int worst = Double.compare(x.voyageBalanceScore(), y.voyageBalanceScore());
        if (worst != 0) return worst < 0;
        int mean = Double.compare(x.meanBalanceScore(), y.meanBalanceScore());
        if (mean != 0) return mean < 0;
        if(Math.abs(x.heavyDistance()-y.heavyDistance())>1e-9)return x.heavyDistance()<y.heavyDistance();
        return distance(a)<distance(b);
    }
    private static double distance(DynamicPlanner.Plan p){return p.result().placements().stream().mapToDouble(v->v.z()).sum();}
}
