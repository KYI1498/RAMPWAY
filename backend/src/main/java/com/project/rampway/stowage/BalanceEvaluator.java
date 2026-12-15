package com.project.rampway.stowage;
import java.util.*;
/** Current onboard set, projected unloading only. No hydrostatic safety claim. */
public final class BalanceEvaluator {
    public record Metrics(double worstMoment,double normalizedWorst,double heavyDistance,double longitudinalOffset,
                          double worstLongitudinalOffset,double normalizedLongitudinal,double worstLongitudinalMoment,
                          double voyageBalanceScore,double meanBalanceScore) {}
    public static Metrics evaluate(DynamicPlanner.Plan plan) {
        var ps=plan.result().placements(); var d=plan.deck();
        double target=BalancePolicy.targetZ(d)/1000, heavyKg=0, heavyDistance=0, initialZ=0;
        var stops=new TreeSet<Integer>(); stops.add(Integer.MIN_VALUE);
        for(var p:ps) {
            var v=p.vehicle(); stops.add(v.exit()); initialZ+=v.kg()*(p.z()/1000-target);
            if(v.type().prefersCenter()){heavyKg+=v.kg();heavyDistance+=v.kg()*Math.abs(p.x())/1000;}
        }
        double worst=0,nx=0,wz=0,nz=0,mz=0, maxCombined=0, sumCombined=0; int segments=0;
        for(int stop:stops){
            double kg=0,x=0,z=0;
            for(var p:ps) if(p.vehicle().exit()>stop){kg+=p.vehicle().kg();x+=StowageEngine.moment(p);z+=p.vehicle().kg()*(p.z()/1000-target);}
            if(kg==0)continue;
            worst=Math.max(worst,Math.abs(x)); nx=Math.max(nx,Math.abs(x)/(kg*d.width()/2000));
            double combined=Math.hypot(x/(kg*d.width()/2000),z/(kg*(d.length()-d.maneuver())/2000));
            maxCombined=Math.max(maxCombined,combined); sumCombined+=combined; segments++;
            mz=Math.max(mz,Math.abs(z)); wz=Math.max(wz,Math.abs(z)/kg); nz=Math.max(nz,Math.abs(z)/(kg*(d.length()-d.maneuver())/2000));
        }
        return new Metrics(worst,nx,heavyKg==0?0:heavyDistance/heavyKg,plan.result().kg()==0?0:Math.abs(initialZ)/plan.result().kg(),wz,nz,mz,maxCombined,segments==0?0:sumCombined/segments);
    }
}
