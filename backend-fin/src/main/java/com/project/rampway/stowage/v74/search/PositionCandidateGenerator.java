package com.project.rampway.stowage.v74.search;

import com.project.rampway.stowage.v74.*;
import java.util.*;
public final class PositionCandidateGenerator {
    public static List<Double> generate(double low,double high,double target,double balanced,boolean expand) {
        if(low>high) return List.of();
        var values=new LinkedHashSet<Double>(); values.add(high);
        if(expand) {
            values.add(low);
            values.add(Math.max(low,Math.min(high,target)));
            values.add(Math.max(low,Math.min(high,balanced)));
            for(int i=1;i<4;i++) values.add(low+(high-low)*i/4);
        }
        return List.copyOf(values);
    }
}
