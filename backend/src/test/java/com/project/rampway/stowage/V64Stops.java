package com.project.rampway.stowage;

import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

/** 실제 중간 기항지 입력으로 네 전략의 잔류 차량 보호를 비교한다. */
public final class V64Stops {
    private static String ids(List<StowageEngine.Placement> placements) {
        return placements.stream().map(p -> Long.toString(p.vehicle().id())).sorted()
                .collect(Collectors.joining("|"));
    }
    private static String rejections(StowageEngine.Result result) {
        return result.rejected().stream().map(r -> r.id() + ":" + r.reason()).collect(Collectors.joining("|"));
    }
    private static void record(PrintWriter out, PrintWriter legs, int profile, PlacementStrategy strategy, int stop,
                               AdaptiveStowagePlanner.Outcome outcome, List<StowageEngine.Vehicle> arrivals,
                               List<StowageEngine.Placement> fixed, List<StowageEngine.Placement> unloaded) {
        var plan = outcome.plan();
        new PlacementValidator().validate(plan, stop, fixed, arrivals);
        var metrics = BalanceEvaluator.evaluate(plan);
        double weight = plan.result().kg();
        double mx = plan.result().momentKgM();
        double mz = plan.result().placements().stream().mapToDouble(p -> p.vehicle().kg()
                * (p.z() - BalancePolicy.targetZ(plan.deck())) / 1000).sum();
        out.printf(Locale.ROOT, "%s,%s,%d,%s,%d,%d,%s,%s,%.2f,%.3f,%.3f,%.9f,%.9f,%.3f,PASS%n",
                V63Tests.profile(profile), strategy, stop,
                outcome.selected() == null ? "BASELINE" : outcome.selected(),
                plan.result().placements().size(), plan.result().rejected().size(),
                ids(plan.result().placements()), rejections(plan.result()), weight, mx, mz,
                metrics.voyageBalanceScore(), metrics.meanBalanceScore(), outcome.elapsedNanos()/1_000_000.0);
        double dx = weight == 0 ? 0 : mx * 1000 / weight;
        double dz = weight == 0 ? 0 : mz * 1000 / weight;
        double ex = dx / (plan.deck().width() / 2.0);
        double ez = dz / ((plan.deck().length() - plan.deck().maneuver()) / 2.0);
        String loaded = plan.result().placements().stream().filter(p -> arrivals.contains(p.vehicle()))
                .map(p -> Long.toString(p.vehicle().id())).sorted().collect(Collectors.joining("|"));
        legs.printf(Locale.ROOT, "STOP%d,%s,1.00,%s,%d,N/A,\"%s\",%d,\"%s\",\"%s\",%.3f,%.6f,%.6f,%.6f,%.6f,%.9f,%.9f,%.9f,%.3f,%.3f%n",
                stop, V63Tests.profile(profile), strategy, stop, ids(plan.result().placements()),
                plan.result().placements().size(), ids(unloaded), loaded, weight, dx,
                BalancePolicy.targetZ(plan.deck()) + dz, dx, dz, ex, ez, Math.hypot(ex, ez), mx, mz);
        out.flush(); legs.flush();
    }
    public static void main(String[] args) throws Exception {
        int runs=0;
        try (var out = new PrintWriter(Files.newBufferedWriter(Path.of(args[0])));
             var legs = new PrintWriter(Files.newBufferedWriter(Path.of(args[1])))) {
            legs.println("scenario,profile,cap_ratio,strategy,stop_order,stop_id,active_ids,active_count,unloaded_ids,newly_loaded_ids,W_kg,Gx_mm,Gz_mm,Dx_mm,Dz_mm,Ex,Ez,E,Mx_kgm,Mz_kgm");
            out.println("profile,strategy,stop,selected,placed,rejected,ids,rejections,weight_kg,mx_kgm,mz_kgm,voyage_max,voyage_mean,time_ms,validation");
            for (int profile=0; profile<2; profile++) for (var strategy:PlacementStrategy.values()) {
                var arrivals = new ArrayList<StowageEngine.Vehicle>();
                for (int i=0; i<10; i++) arrivals.add(V63Tests.vehicle(3000+i,1,profile,0,1+i%4));
                arrivals.add(V63Tests.vehicle(3010,7,profile,0,1));
                arrivals.add(V63Tests.vehicle(3011,8,profile,0,4));
                var planner = new AdaptiveStowagePlanner();
                var result = planner.initial(V63Tests.deck(1),0,arrivals,strategy,false,null);
                record(out,legs,profile,strategy,0,result,arrivals,List.of(),List.of()); runs++;
                for (int stop=1; stop<=2; stop++) {
                    final int current=stop;
                    var remaining=result.plan().result().placements().stream()
                            .filter(p -> p.vehicle().exit()>current).toList();
                    var unloaded=result.plan().result().placements().stream()
                            .filter(p -> p.vehicle().exit()<=current).toList();
                    var incoming=stop==1?List.of(V63Tests.vehicle(3012,7,profile,1,3))
                            :List.of(V63Tests.vehicle(3013,0,profile,2,4),V63Tests.vehicle(3014,0,profile,2,4));
                    result=planner.next(result.plan(),stop,remaining,incoming,strategy);
                    record(out,legs,profile,strategy,stop,result,incoming,remaining,unloaded); runs++;
                }
            }
        }
        System.out.println("PASS stop results="+runs+" fixed-position validation");
    }
}
