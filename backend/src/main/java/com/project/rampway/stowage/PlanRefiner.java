package com.project.rampway.stowage;
import java.util.*;
/** Local search over Z for an already validated initial plan. This is not a global optimizer. */
public final class PlanRefiner {
    public static DynamicPlanner.Plan refine(DynamicPlanner.Plan original, int stop, List<StowageEngine.Vehicle> arrivals, int stepMm, int maxPasses) {
        return refine(original, stop, arrivals, stepMm, maxPasses, new PlacementValidator());
    }
    static DynamicPlanner.Plan refine(DynamicPlanner.Plan original, int stop, List<StowageEngine.Vehicle> arrivals, int stepMm, int maxPasses, PlacementValidator validator) {
        if (stepMm <= 0 || maxPasses < 0) throw new IllegalArgumentException("Invalid search limit");
        validator.validate(original, stop, List.of(), arrivals);
        var best = original;
        for (int pass=0; pass<maxPasses; pass++) {
            boolean changed=false;
            for (int i=0; i<best.result().placements().size(); i++) {
                var current=best; var p=current.result().placements().get(i); var d=current.deck();
                double low=d.maneuver()+d.wall()+p.vehicle().length()/2.0;
                double high=d.length()-d.wall()-p.vehicle().length()/2.0;
                for(double z=low; z<=high; z+=stepMm) {
                    var placements=new ArrayList<>(current.result().placements());
                    placements.set(i,new StowageEngine.Placement(p.vehicle(),p.lane(),p.x(),z,p.loadingOrder()));
                    var r=current.result();
                    var trial=new DynamicPlanner.Plan(d,new StowageEngine.Result(List.copyOf(placements),r.rejected(),r.kg(),r.momentKgM()));
                    try { validator.validate(trial,stop,List.of(),arrivals); }
                    catch (IllegalStateException ex) { continue; }
                    if (PlanComparator.better(trial,best)) best=trial;
                }
                if (best!=current) changed=true;
            }
            if(!changed) break;
        }
        return best;
    }
}
