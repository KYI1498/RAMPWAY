package com.project.rampway.stowage;

import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/** V6.4가 실제 수용한 집합을 고정해 기존/새 목표를 비교한다. */
public final class V65Experiment {
    private static final double REFERENCE_WEIGHT_KG=175277;
    private static PrintWriter summary,legs,coordinates;
    private static List<String> originalLines;
    private static List<String> originalHeader;
    private static int checks, cases;
    private static Map<String,String> originalRow;
    private static final int[][] DEMANDS={{10,12,3,1,1},{8,8,4,1,2,0,0,1},{4,4,2,2,2,0,0,1,0,1},
            {4,4,2,0,0,0,0,0,1},{4,4,2,0,0,0,0,2},{4,4,2,0,0,0,0,1,1},
            {1,1,1,1,1,1,1,1,1,1,1,1,1,1,1}};
    private static void check(boolean condition,String message){checks++;if(!condition)throw new AssertionError(message);}
    private static String ids(List<StowageEngine.Placement> placements){return placements.stream().map(p->p.vehicle().id()).sorted().map(String::valueOf).collect(Collectors.joining("|"));}
    private static Map<String,String> original(String scenario,int profile,double ratio) {
        String p=V63Tests.profile(profile), cap=String.format(Locale.ROOT,"%.2f",ratio);
        return originalLines.stream().skip(1).map(line->V65Replay.row(originalHeader,line))
                .filter(x->x.get("scenario").equals(scenario)&&x.get("profile").equals(p)
                        &&x.get("cap_ratio").equals(cap)&&x.get("requested_strategy").equals("AUTO"))
                .findFirst().orElseThrow();
    }
    private static List<StowageEngine.Vehicle> input(String scenario,int profile) {
        if(scenario.equals("MIXED15"))return V63Tests.mixed(profile);
        if(scenario.startsWith("FIXED"))return V63Tests.fixed9(profile);
        return V63Tests.repeat(DEMANDS[Integer.parseInt(scenario.substring(7))],profile,false);
    }
    private static DynamicPlanner.Plan removeRejections(DynamicPlanner.Plan plan) {
        var r=plan.result();return new DynamicPlanner.Plan(plan.deck(),new StowageEngine.Result(r.placements(),List.of(),r.kg(),r.momentKgM()));
    }
    private static void writePlan(String scenario,int profile,double cap,String objective,String source,
                                  DynamicPlanner.Plan plan,long nanos,boolean used,int patterns,boolean limited,
                                  MassWeightedBalanceEvaluator.Voyage base) {
        var m=MassWeightedBalanceEvaluator.evaluate(plan,REFERENCE_WEIGHT_KG,0);
        var before=base==null?m:base;
        summary.printf(Locale.ROOT,"%s,%s,%.2f,%s,%s,%s,%.0f,true,%d,%s,%.3f,%.12f,%.12f,%.12f,%.12f,%d,%d,%.3f,%.3f,%d,%d,%.12f,%.12f,%.12f,%s,%.3f,%d,%s,PASS",
                scenario,V63Tests.profile(profile),cap,objective.equals("BASELINE")?"BASELINE_REGENERATED":"OPTIMIZE",
                objective,source,REFERENCE_WEIGHT_KG,plan.result().placements().size(),V65Replay.csv(ids(plan.result().placements())),
                plan.result().kg(),m.centerMax(),m.centerMean(),m.weightedMax(),m.weightedMean(),m.worstCenterStop(),m.worstWeightedStop(),
                m.maxAbsMx(),m.maxAbsMz(),m.maxAbsMxStop(),m.maxAbsMzStop(),before.weightedMax(),m.weightedMax()-before.weightedMax(),
                m.centerMax()-before.centerMax(),used,nanos/1e6,patterns,limited);
        double floorArea=plan.result().placements().stream().mapToDouble(p->(double)p.vehicle().length()*p.vehicle().width()).sum()
                / (plan.deck().width()*(double)(plan.deck().length()-plan.deck().maneuver()));
        double cargo=plan.result().placements().stream().filter(p->p.vehicle().type().prefersCenter())
                .mapToDouble(p->p.vehicle().kg()).sum();
        double cargoRatio=plan.result().kg()==0?0:cargo/plan.result().kg();
        double maxVehicle=plan.result().placements().stream().mapToDouble(p->p.vehicle().kg()).max().orElse(0);
        // 고정 입력 집합과 기존 수용 결과를 구분해 기록한다.
        summary.printf(Locale.ROOT,",AUTO,%s,%s,%d,%s,0,%s,%.9f,%.9f,%.9f,%.9f,%.3f,%s%n",
                V65Replay.csv(source.equals("V64_AUTO")?originalRow.get("selected_strategy"):source),
                originalRow.get("preferred_strategy"),plan.result().placements().size(),originalRow.get("input_count"),
                V65Replay.csv(originalRow.get("rejected_ids_and_reasons")),plan.result().kg()/REFERENCE_WEIGHT_KG,
                floorArea,cargoRatio,cargoRatio,maxVehicle,V65Replay.csv(plan.deck().widths().toString()));
        var previousActive=new java.util.TreeSet<Long>();
        for(var segment:m.segments()) {
            String active=plan.result().placements().stream().filter(p->p.vehicle().board()<=segment.stop()&&p.vehicle().exit()>segment.stop())
                    .map(p->p.vehicle().id()).sorted().map(String::valueOf).collect(Collectors.joining("|"));
            legs.printf(Locale.ROOT,"%s,%s,%.2f,%s,%s,%d,%s,%d,%.3f,%.9f,%.9f,%.12f,%.12f,%.12f,%.6f,%.6f,%.0f,%.12f,%.12f,%.12f,%.12f",
                    scenario,V63Tests.profile(profile),cap,objective.equals("BASELINE")?"BASELINE_REGENERATED":"OPTIMIZE",objective,
                    segment.stop(),V65Replay.csv(active),segment.activeCount(),segment.weightKg(),segment.gxMm(),segment.gzMm(),
                    segment.ex(),segment.ez(),segment.centerScore(),segment.mxKgM(),segment.mzKgM(),REFERENCE_WEIGHT_KG,
                    segment.weightRatio(),segment.weightedX(),segment.weightedZ(),segment.weightedScore());
            var activeIds=plan.result().placements().stream().filter(p->p.vehicle().board()<=segment.stop()&&p.vehicle().exit()>segment.stop())
                    .map(p->p.vehicle().id()).collect(java.util.stream.Collectors.toCollection(java.util.TreeSet::new));
            var unloaded=new java.util.TreeSet<>(previousActive);unloaded.removeAll(activeIds);
            var loaded=new java.util.TreeSet<>(activeIds);loaded.removeAll(previousActive);
            legs.printf(Locale.ROOT,",AUTO,N/A,%.9f,%.9f,%s,%s%n",segment.gxMm(),
                    segment.gzMm()-BalancePolicy.targetZ(plan.deck()),V65Replay.csv(unloaded.toString()),V65Replay.csv(loaded.toString()));
            previousActive=activeIds;
        }
        for(var p:plan.result().placements())coordinates.printf(Locale.ROOT,"%s,%s,%.2f,%s,%d,%s,%.3f,%d,%d,%d,%.9f,%.9f,%s%n",
                scenario,V63Tests.profile(profile),cap,objective,p.vehicle().id(),p.vehicle().type(),p.vehicle().kg(),p.vehicle().board(),p.vehicle().exit(),p.lane(),p.x(),p.z(),p.loadingOrder());
        summary.flush();legs.flush();coordinates.flush();
    }
    private static void run(String scenario,int profile,double cap) {
        var input=input(scenario,profile);var deck=V63Tests.deck(cap);var expected=original(scenario,profile,cap);
        originalRow=expected;
        DynamicPlanner.Plan supplied=scenario.equals("FIXED_BASELINE")?V63Tests.baseline(input,true,cap):null;
        long start=System.nanoTime();
        var old=new AdaptiveStowagePlanner().initial(deck,0,input,PlacementStrategy.AUTO,false,supplied);
        long baselineTime=System.nanoTime()-start;
        var oldPlan=removeRejections(old.plan());
        var accepted=oldPlan.result().placements().stream().map(StowageEngine.Placement::vehicle).toList();
        new PlacementValidator().validate(oldPlan,0,List.of(),accepted);
        check(ids(oldPlan.result().placements()).equals(expected.get("placed_ids")),"V64 accepted set mismatch "+scenario);
        var oldMetrics=MassWeightedBalanceEvaluator.evaluate(oldPlan,REFERENCE_WEIGHT_KG,0);
        check(Math.abs(oldMetrics.centerMax()-Double.parseDouble(expected.get("voyage_max")))<1e-8,"V64 score mismatch "+scenario);
        writePlan(scenario,profile,cap,"BASELINE","V64_AUTO",oldPlan,baselineTime,true,0,false,null);
        var optimizer=new SameSetBalanceOptimizer(LoadingGroupPolicy.DEFAULT, AdaptiveStowagePlanner.Config.defaults(), 500, 2);
        for(var objective:BalanceObjective.values()) {
            var out=optimizer.optimize(deck,0,accepted,oldPlan,REFERENCE_WEIGHT_KG,PlacementStrategy.AUTO,objective);
            check(ids(out.plan().result().placements()).equals(ids(oldPlan.result().placements())),"fixed IDs changed");
            if(objective==BalanceObjective.MASS_WEIGHTED_MOMENT)
                check(out.finalMetrics().weightedMax()<=oldMetrics.weightedMax()+1e-12,"weighted baseline regression");
            writePlan(scenario,profile,cap,objective.name(),out.candidateSource(),out.plan(),out.elapsedNanos(),out.baselineUsed(),out.evaluatedLanePatterns(),out.limitReached(),oldMetrics);
        }
        cases++;
        System.out.printf(Locale.ROOT,"PASS %s %s cap=%.2f fixed=%d%n",scenario,V63Tests.profile(profile),cap,accepted.size());System.out.flush();
    }
    public static void main(String[] args) throws Exception {
        Path out=Path.of(args[0]);Files.createDirectories(out);originalLines=Files.readAllLines(Path.of(args[1]));originalHeader=V65Replay.parse(originalLines.getFirst());
        try(var s=new PrintWriter(Files.newBufferedWriter(out.resolve("test-results.csv")));
            var l=new PrintWriter(Files.newBufferedWriter(out.resolve("leg-results.csv")));
            var c=new PrintWriter(Files.newBufferedWriter(out.resolve("placements.csv")))) {
            summary=s;legs=l;coordinates=c;
            summary.println("scenario,profile,cap_ratio,phase,balance_objective,candidate_source,reference_weight_kg,same_vehicle_set,placed_count,placed_ids,loaded_kg,voyage_max,voyage_mean,voyage_weighted_max,voyage_weighted_mean,worst_E_stop_order,worst_Ew_stop_order,max_abs_mx_kgm,max_abs_mz_kgm,max_abs_mx_stop_order,max_abs_mz_stop_order,baseline_weighted_max,delta_weighted_max,delta_center_max,baseline_candidate_used,time_ms,explored_lane_patterns,limit_reached,validation,requested_strategy,selected_strategy,preferred_strategy,input_count,original_input_count,rejected_count,original_rejected_ids_and_reasons,loaded_budget_ratio,floor_area_ratio,cargo_weight_ratio_input,cargo_weight_ratio_placed,max_vehicle_kg,lane_pattern");
            legs.println("scenario,profile,cap_ratio,phase,balance_objective,stop_order,active_ids,active_count,W_kg,Gx_mm,Gz_mm,Ex,Ez,E,Mx_kgm,Mz_kgm,reference_weight_kg,remaining_weight_ratio,Ewx,Ewz,Ew,strategy,stop_id,Dx_mm,Dz_mm,unloaded_ids,newly_loaded_ids");
            coordinates.println("scenario,profile,cap_ratio,balance_objective,vehicle_id,type,kg,board,exit,lane,x_mm,z_mm,loading_order");
            for(int profile=0;profile<2;profile++)for(double cap:new double[]{.8,1}) {
                run("MIXED15",profile,cap);
                for(int i=0;i<7;i++)run("DEMAND_"+i,profile,cap);
                run("FIXED_SEARCH",profile,cap);run("FIXED_BASELINE",profile,cap);
            }
        }
        System.out.println("PASS experiments="+cases+" result_rows="+(cases*3)+" assertions="+checks);
    }
}
