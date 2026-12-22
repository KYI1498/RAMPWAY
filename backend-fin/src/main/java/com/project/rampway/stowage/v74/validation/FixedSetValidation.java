package com.project.rampway.stowage.v74.validation;

import com.project.rampway.stowage.v74.search.CasingPlanner;

import com.project.rampway.stowage.v74.model.LoadingGroupPolicy;
import com.project.rampway.stowage.v74.*;
import java.util.*;
/** Separates geometric validity from the contract that every requested vehicle is present. */
public final class FixedSetValidation {
    public record Result(Set<Long> expectedIds, Set<Long> placedIds, Set<Long> missingIds,
                         Set<Long> extraIds, Set<Long> duplicateIds, boolean geometryPass,
                         String status, boolean overallSuccess, boolean balanceComparable) { }
    private FixedSetValidation() { }
    public static Result verify(List<StowageEngine.Vehicle> input, CasingPlanner.LayoutPlan layout,
                                int stop, LoadingGroupPolicy policy) {
        var expected=new TreeSet<Long>();var duplicate=new TreeSet<Long>();
        for(var v:input) if(!expected.add(v.id()))duplicate.add(v.id());
        var placed=new TreeSet<Long>(); boolean geometry=false;
        if(layout!=null){
            for(var p:layout.plan().result().placements()) if(!placed.add(p.vehicle().id()))duplicate.add(p.vehicle().id());
            try {new PlacementValidator(policy).validate(layout.plan(),stop,List.of(),input,layout.geometry());geometry=true;}
            catch(IllegalArgumentException|IllegalStateException ignored) { }
        }
        var missing=new TreeSet<>(expected);missing.removeAll(placed);
        var extra=new TreeSet<>(placed);extra.removeAll(expected);
        boolean complete=geometry&&missing.isEmpty()&&extra.isEmpty()&&duplicate.isEmpty();
        String status=complete?"FULL_SET_PASS":layout==null?"NO_FULL_SET_FOUND":"INCOMPLETE_OR_INVALID";
        return new Result(Set.copyOf(expected),Set.copyOf(placed),Set.copyOf(missing),Set.copyOf(extra),Set.copyOf(duplicate),geometry,status,complete,complete);
    }
}
