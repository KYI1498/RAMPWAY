package com.project.rampway.stowage.v74;

import java.util.*;
import com.project.rampway.stowage.v74.ZonePlan.Car;

/** Ordering hint only. A blocked straight corridor does not prove that a swept path is impossible. */
final class UnloadAccessHeuristic {
    private UnloadAccessHeuristic() {}

    static boolean aheadInCorridor(Car front, Car rear) {
        return front.hi()+600<=rear.lo()
                && Math.abs(front.x()-rear.x())<(front.v().width()+rear.v().width())/2d+600;
    }

    static int risk(Collection<Car> cars) {
        int risk=0;
        for(var rear:cars)for(var front:cars) {
            if(front==rear || front.v().board()>=rear.v().exit() || !aheadInCorridor(front,rear))continue;
            if(front.v().exit()>rear.v().exit())risk+=8;
            else if(front.v().exit()==rear.v().exit())risk+=1;
        }
        return risk;
    }

    static List<Car> repairTargets(Collection<Car> cars, long failedId, int stop) {
        var target=cars.stream().filter(c->c.v().id()==failedId).findFirst().orElse(null);
        if(target==null)return List.of();
        var result=new ArrayList<Car>();result.add(target);
        cars.stream().filter(c->c!=target && c.v().board()<=stop && c.v().exit()>=stop
                && aheadInCorridor(c,target)).sorted(Comparator.comparingDouble(Car::z).thenComparingLong(c->c.v().id()))
                .forEach(result::add);
        return List.copyOf(result);
    }
}
