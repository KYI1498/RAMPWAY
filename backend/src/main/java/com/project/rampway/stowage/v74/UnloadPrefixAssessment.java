package com.project.rampway.stowage.v74;

import java.util.*;
import com.project.rampway.stowage.v74.ZonePlan.Car;

/** Bounded, verified prefix probe used only to rank unconfirmed layouts. */
final class UnloadPrefixAssessment {
    record Result(int due,int verified,int attempts) {}
    private UnloadPrefixAssessment() {}

    static Result assess(Collection<Car> cars,int stop) {
        var live=new TreeMap<Long,Car>();
        for(var c:cars)if(c.v().board()<stop && c.v().exit()>=stop)live.put(c.v().id(),c);
        var due=live.values().stream().filter(c->c.v().exit()==stop)
                .sorted(Comparator.comparingDouble(Car::z).thenComparingLong(c->c.v().id())).toList();
        var pending=new ArrayList<>(due);int attempts=0,verified=0;
        var gate=FreeSpaceAccess.Gate.defaultGate();
        while(!pending.isEmpty() && attempts<12) {
            boolean progress=false;
            for(var car:List.copyOf(pending)) {
                if(attempts>=12)break;
                attempts++;
                var result=FreeSpaceAccess.plan(stop,verified,false,car,gate,live.values(),300,1000);
                if(result.proof()==null)continue;
                FreeSpaceVerifier.verify(result.proof(),stop,verified,false,car,gate,live.values());
                live.remove(car.v().id());pending.remove(car);verified++;progress=true;
            }
            if(!progress)break;
        }
        return new Result(due.size(),verified,attempts);
    }
}
