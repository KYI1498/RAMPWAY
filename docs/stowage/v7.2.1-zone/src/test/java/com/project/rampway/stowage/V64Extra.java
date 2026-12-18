package com.project.rampway.stowage;
import java.nio.file.*;
import java.util.*;
/** 대수와 중량 비율이 다른 입력 및 같은 총중량의 집중도 차이. */
public final class V64Extra {
    private static StowageEngine.Vehicle vehicle(long id,VehicleType type,double kg) {
        return new StowageEngine.Vehicle(id,type,PriorityType.GENERAL,4845,1835,1455,kg,0,4);
    }
    public static void main(String[] args) throws Exception {
        var samples=new LinkedHashMap<String,List<StowageEngine.Vehicle>>();
        int[] counts=new int[15]; counts[1]=20; counts[8]=2;
        samples.put("passengers20_truck25t2",V63Tests.repeat(counts,1,false));
        samples.put("equal_weight_concentrated",List.of(vehicle(1,VehicleType.MEDIUM,2500),vehicle(3,VehicleType.MEDIUM,2500),vehicle(2,VehicleType.TRUCK_1T,5000)));
        samples.put("equal_weight_spread",List.of(vehicle(1,VehicleType.MEDIUM,2500),vehicle(4,VehicleType.MEDIUM,2500),vehicle(2,VehicleType.TRUCK_1T,2500),vehicle(3,VehicleType.TRUCK_1T,2500)));
        var lines=new ArrayList<String>();
        for(var sample:samples.entrySet()) {
            var planner=new AdaptiveStowagePlanner();
            var out=planner.initial(V63Tests.deck(1),0,sample.getValue(),PlacementStrategy.AUTO,false,null);
            new PlacementValidator().validate(out.plan(),0,List.of(),sample.getValue());
            var d=out.demand();
            if(sample.getKey().equals("passengers20_truck25t2") && (d.cargoRatio()<.70 || d.preferred()!=PlacementStrategy.BALANCE_FIRST))throw new AssertionError("weight-based classification");
            lines.add(String.format(Locale.ROOT,"%s total_kg=%.0f cargo_ratio=%.6f max_vehicle_ratio=%.6f preferred=%s selected=%s placed=%d score=%.8f",sample.getKey(),d.totalKg(),d.cargoRatio(),d.maxVehicleRatio(),d.preferred(),out.selected(),out.plan().result().placements().size(),BalanceEvaluator.evaluate(out.plan()).voyageBalanceScore()));
        }
        Files.write(Path.of(args[0]),lines); System.out.println("PASS extra scenarios="+lines.size());
    }
}
