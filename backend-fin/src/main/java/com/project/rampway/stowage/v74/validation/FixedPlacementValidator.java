package com.project.rampway.stowage.v74.validation;

import com.project.rampway.stowage.v74.search.DynamicPlanner;

import com.project.rampway.stowage.v74.*;

import java.util.*;
import com.project.rampway.stowage.v74.voyage.MultiStopPlanner.State;
import com.project.rampway.stowage.v74.StowageEngine.*;

/** Independent event ledger plus the existing geometric validator. */
public final class FixedPlacementValidator {
    private static void require(boolean ok) {
        if(!ok) throw new IllegalStateException("FIXED_CONFLICT or ledger mismatch");
    }
    public static void validate(State s,int order) {
        var d=s.layout().deck();
        double moment=s.cars().stream().mapToDouble(p->p.vehicle().kg()*p.x()/1000).sum();
        var result=new Result(s.cars(),List.of(),s.kg(),moment);
        new PlacementValidator().validate(new DynamicPlanner.Plan(d,result),order,s.cars(),List.of(),s.layout().geometry());
    }
    public static void transition(State before,State after,Set<Long> off,List<StowageEngine.Vehicle> additions) {
        var expected=new HashMap<Long,StowageEngine.Vehicle>();
        var actual=new HashMap<Long,Placement>();
        for(var p:after.cars()) require(actual.put(p.vehicle().id(),p)==null);
        require(before.ids().containsAll(off) && before.ids().size()==before.cars().size());
        double kg=before.kg();
        for(var p:before.cars()) {
            long id=p.vehicle().id();
            if(off.contains(id)) { kg-=p.vehicle().kg(); continue; }
            expected.put(id,p.vehicle());
            var q=actual.get(id);
            int i=p.lane();
            require(q!=null && i==q.lane() && p.x()==q.x() && p.z()==q.z()
                    && before.layout().widths().get(i).equals(after.layout().widths().get(i))
                    && before.layout().centers().get(i).equals(after.layout().centers().get(i)));
            for(var a:after.cars()) if(!before.ids().contains(a.vehicle().id()))
                require(a.lane()!=i || a.z()<p.z());
        }
        for(var v:additions) {
            require(!before.ids().contains(v.id()) && expected.put(v.id(),v)==null);
            kg+=v.kg();
        }
        require(expected.keySet().equals(actual.keySet()) && Math.abs(kg-after.kg())<1e-6);
        expected.forEach((id,v)->require(v.equals(actual.get(id).vehicle())));
    }
}

