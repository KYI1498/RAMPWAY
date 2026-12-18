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

/** 保存된 V6.5 배치를 복원·검증하고 같은 차량 집합을 장애물 갑판에서 탐색한다. */
public final class V66V65Fixed {
    private static final int BUDGET=3000;
    private static final double REF=175277;
    private static final int[][] DEMANDS={{10,12,3,1,1},{8,8,4,1,2,0,0,1},{4,4,2,2,2,0,0,1,0,1},
            {4,4,2,0,0,0,0,0,1},{4,4,2,0,0,0,0,2},{4,4,2,0,0,0,0,1,1},
            {1,1,1,1,1,1,1,1,1,1,1,1,1,1,1}};
    static String q(Object value){return "\""+value.toString().replace("\"","\"\"")+"\"";}
    static String ids(List<StowageEngine.Placement> ps){return ps.stream().map(p->p.vehicle().id()).sorted().map(String::valueOf).collect(Collectors.joining("|"));}
    static List<Map<String,String>> read(Path p)throws Exception{var lines=Files.readAllLines(p);var h=V65Replay.parse(lines.getFirst());return lines.stream().skip(1).map(x->V65Replay.row(h,x)).toList();}
    static List<StowageEngine.Vehicle> input(String name){return name.equals("MIXED15")?V63Tests.mixed(1):V63Tests.repeat(DEMANDS[Integer.parseInt(name.substring(7))],1,false);}
    static int[] widths(String text){return Arrays.stream(text.substring(1,text.length()-1).split(",")).map(String::trim).mapToInt(Integer::parseInt).toArray();}
    public static void main(String[] args)throws Exception {
        var summary=read(Path.of(args[0]));var coordinates=read(Path.of(args[1]));Path output=Path.of(args[2]);
        int cases=0,valid=0,notFound=0;
        try(var out=new PrintWriter(Files.newBufferedWriter(output.resolve("v65-fixed-comparison.csv")));
            var legs=new PrintWriter(Files.newBufferedWriter(output.resolve("v65-fixed-legs.csv")));
            var placements=new PrintWriter(Files.newBufferedWriter(output.resolve("v65-fixed-placements.csv")))) {
            out.println("scenario,profile,cap_ratio,layout_id,wall_gap_mm,phase,strategy,balance_objective,expected_count,placed_count,placed_ids,loaded_kg,voyage_max,voyage_mean,voyage_weighted_max,voyage_weighted_mean,max_abs_mx_kgm,max_abs_mz_kgm,worst_E_stop_order,worst_Ew_stop_order,baseline_v65_max_E,baseline_v65_max_Ew,baseline_v65_max_Mz_kgm,time_ms,explored_candidates,limit_reached,search_status,validation,path_validation,clearance_policy_id,seed,lane_pattern,lane_centers_mm,same_vehicle_set");
            legs.println("scenario,layout_id,stop_order,active_ids,active_count,W_kg,Gx_mm,Gz_mm,E,Ew,Mx_kgm,Mz_kgm,reference_weight_kg,profile,cap_ratio,wall_gap_mm,phase,strategy,balance_objective,clearance_policy_id,seed");
            placements.println("scenario,layout_id,vehicle_id,type,kg,length_mm,width_mm,height_mm,board,exit,lane,x_mm,z_mm,loading_order,profile,cap_ratio,wall_gap_mm,phase,strategy,balance_objective,clearance_policy_id,seed");
            for(String scenario:List.of("MIXED15","DEMAND_1","DEMAND_2","DEMAND_3")) {
                var baselineRow=summary.stream().filter(x->x.get("scenario").equals(scenario)&&x.get("profile").equals("PDF_REFERENCE")&&x.get("cap_ratio").equals("1.00")&&x.get("balance_objective").equals("MASS_WEIGHTED_MOMENT")).findFirst().orElseThrow();
                var laneWidths=Arrays.stream(widths(baselineRow.get("lane_pattern"))).boxed().toList();
                var d=new StowageEngine.Deck(12175,38670,4500,6000,600,300,REF,laneWidths);
                var candidates=input(scenario);var ps=new ArrayList<StowageEngine.Placement>();
                for(var r:coordinates)if(r.get("scenario").equals(scenario)&&r.get("profile").equals("PDF_REFERENCE")&&r.get("cap_ratio").equals("1.00")&&r.get("balance_objective").equals("MASS_WEIGHTED_MOMENT")) {
                    long id=Long.parseLong(r.get("vehicle_id"));var vehicle=candidates.stream().filter(v->v.id()==id).findFirst().orElseThrow();
                    if(Math.abs(vehicle.kg()-Double.parseDouble(r.get("kg")))>1e-9||vehicle.board()!=Integer.parseInt(r.get("board"))||vehicle.exit()!=Integer.parseInt(r.get("exit")))throw new AssertionError("fixture mismatch");
                    ps.add(new StowageEngine.Placement(vehicle,Integer.parseInt(r.get("lane")),Double.parseDouble(r.get("x_mm")),Double.parseDouble(r.get("z_mm")),Integer.valueOf(r.get("loading_order"))));
                }
                double weight=ps.stream().mapToDouble(p->p.vehicle().kg()).sum(),mx=ps.stream().mapToDouble(StowageEngine::moment).sum();
                var baseline=new DynamicPlanner.Plan(d,new StowageEngine.Result(List.copyOf(ps),List.of(),weight,mx));
                var accepted=ps.stream().map(StowageEngine.Placement::vehicle).toList();var geometry=DeckGeometry.centered(d,List.of());
                new PlacementValidator().validate(baseline,0,List.of(),accepted,geometry);
                var reference=MassWeightedBalanceEvaluator.evaluate(baseline,REF,0);
                if(Math.abs(reference.weightedMax()-Double.parseDouble(baselineRow.get("voyage_weighted_max")))>1e-8)throw new AssertionError("V65 baseline mismatch "+scenario);
                for(int length:new int[]{0,3000,5000,7000}) {
                    var target=V66Fixtures.deck(300,1);var obstacles=V66Fixtures.obstacles(target,length);
                    var incumbent=length==0?new CasingPlanner.LayoutPlan(baseline,geometry):null;
                    var result=new CasingPlanner(LoadingGroupPolicy.DEFAULT,BUDGET,REF).initial(target,0,accepted,obstacles,PlacementStrategy.AUTO,BalanceObjective.MASS_WEIGHTED_MOMENT,true,incumbent);
                    String layout=length==0?"OPEN":"CASING_L"+length;cases++;
                    if(result.result()==null) {
                        out.printf(Locale.ROOT,"%s,PDF_REFERENCE,1.00,%s,300,FIXED_V65,AUTO,MASS_WEIGHTED_MOMENT,%d,0,\"\",0,N/A,N/A,N/A,N/A,N/A,N/A,N/A,N/A,%.9f,%.9f,%.3f,%.3f,%d,%s,%s,NOT_VALIDATED,STRAIGHT_LANE_ONLY,DIR_600_600_1000,N/A,N/A,N/A,N/A%n",scenario,layout,accepted.size(),reference.centerMax(),reference.weightedMax(),reference.maxAbsMz(),result.elapsedNanos()/1e6,result.exploredCandidates(),result.limitReached(),result.status());notFound++;continue;
                    }
                    var lp=result.result();var plan=lp.plan();new PlacementValidator().validate(plan,0,List.of(),accepted,lp.geometry());
                    if(!ids(plan.result().placements()).equals(ids(ps)))throw new AssertionError("fixed IDs changed");
                    var m=MassWeightedBalanceEvaluator.evaluate(plan,REF,0);
                    if (length==0 && m.weightedMax()>reference.weightedMax()+1e-12)
                        throw new AssertionError("V65 OPEN baseline not preserved");
                    valid++;
                    out.printf(Locale.ROOT,"%s,PDF_REFERENCE,1.00,%s,300,FIXED_V65,AUTO,MASS_WEIGHTED_MOMENT,%d,%d,%s,%.3f,%.9f,%.9f,%.9f,%.9f,%.3f,%.3f,%d,%d,%.9f,%.9f,%.3f,%.3f,%d,%s,%s,PASS,STRAIGHT_LANE_ONLY,DIR_600_600_1000,N/A,%s,%s,true%n",scenario,layout,accepted.size(),plan.result().placements().size(),q(ids(plan.result().placements())),plan.result().kg(),m.centerMax(),m.centerMean(),m.weightedMax(),m.weightedMean(),m.maxAbsMx(),m.maxAbsMz(),m.worstCenterStop(),m.worstWeightedStop(),reference.centerMax(),reference.weightedMax(),reference.maxAbsMz(),result.elapsedNanos()/1e6,result.exploredCandidates(),result.limitReached(),result.status(),q(plan.deck().widths()),q(lp.geometry().laneCenters()));
                    for(var seg:m.segments()) {String active=plan.result().placements().stream().filter(p->p.vehicle().exit()>seg.stop()).map(p->p.vehicle().id()).sorted().map(String::valueOf).collect(Collectors.joining("|"));
                        legs.printf(Locale.ROOT,"%s,%s,%d,%s,%d,%.3f,%.6f,%.6f,%.9f,%.9f,%.3f,%.3f,%.0f,PDF_REFERENCE,1.00,300,FIXED_V65,AUTO,MASS_WEIGHTED_MOMENT,DIR_600_600_1000,N/A%n",scenario,layout,seg.stop(),q(active),seg.activeCount(),seg.weightKg(),seg.gxMm(),seg.gzMm(),seg.centerScore(),seg.weightedScore(),seg.mxKgM(),seg.mzKgM(),REF);}
                    for(var p:plan.result().placements()){var v=p.vehicle();placements.printf(Locale.ROOT,"%s,%s,%d,%s,%.3f,%d,%d,%d,%d,%d,%d,%.9f,%.9f,%s,PDF_REFERENCE,1.00,300,FIXED_V65,AUTO,MASS_WEIGHTED_MOMENT,DIR_600_600_1000,N/A%n",scenario,layout,v.id(),v.type(),v.kg(),v.length(),v.width(),v.height(),v.board(),v.exit(),p.lane(),p.x(),p.z(),p.loadingOrder());}
                }
                System.out.println("PASS restored V65 fixed baseline="+scenario+" vehicles="+ps.size());System.out.flush();
            }
        }
        System.out.println("TOTAL fixed_v65="+cases+" validated="+valid+" not_found="+notFound+" budget="+BUDGET);
    }
}
