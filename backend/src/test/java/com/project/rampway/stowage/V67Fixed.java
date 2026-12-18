package com.project.rampway.stowage;

import java.io.PrintWriter;
import java.nio.file.*;
import java.util.*;
import java.util.stream.Collectors;

/** V6.5 확정 집합 및 V6.6 유효 후보를 재검증하고 OPEN 포함 관계를 시험한다. */
public final class V67Fixed {
    private static List<Map<String,String>> read(Path p)throws Exception {var l=Files.readAllLines(p);var h=V65Replay.parse(l.getFirst());return l.stream().skip(1).map(x->V65Replay.row(h,x)).toList();}
    private static String ids(CasingPlanner.LayoutPlan plan){return plan.plan().result().placements().stream().map(p->p.vehicle().id()).sorted().map(String::valueOf).collect(Collectors.joining("|"));}
    private static List<Double> doubles(String text){return Arrays.stream(text.substring(1,text.length()-1).split(",")).map(String::trim).map(Double::parseDouble).toList();}
    private static RecoveryPlanner.Seed planFromV65(String scenario,List<Map<String,String>> summary,List<Map<String,String>> coords){
        var row=summary.stream().filter(x->x.get("scenario").equals(scenario)&&x.get("profile").equals("PDF_REFERENCE")&&x.get("cap_ratio").equals("1.00")&&x.get("balance_objective").equals("MASS_WEIGHTED_MOMENT")).findFirst().orElseThrow();
        var widths=doubles(row.get("lane_pattern")).stream().map(Double::intValue).toList();
        var deck=new StowageEngine.Deck(12175,38670,4500,6000,600,300,175277,widths);var requested=V67Archive.requested(scenario,1);var ps=new ArrayList<StowageEngine.Placement>();
        for(var x:coords)if(x.get("scenario").equals(scenario)&&x.get("profile").equals("PDF_REFERENCE")&&x.get("cap_ratio").equals("1.00")&&x.get("balance_objective").equals("MASS_WEIGHTED_MOMENT")){
            long id=Long.parseLong(x.get("vehicle_id"));var v=requested.stream().filter(t->t.id()==id).findFirst().orElseThrow();
            if(v.kg()!=Double.parseDouble(x.get("kg"))||v.board()!=Integer.parseInt(x.get("board"))||v.exit()!=Integer.parseInt(x.get("exit")))throw new AssertionError("V65 input mismatch");
            ps.add(new StowageEngine.Placement(v,Integer.parseInt(x.get("lane")),Double.parseDouble(x.get("x_mm")),Double.parseDouble(x.get("z_mm")),Integer.valueOf(x.get("loading_order"))));
        }
        return makeSeed(deck,DeckGeometry.centered(deck,List.of()),ps);
    }
    private static RecoveryPlanner.Seed makeSeed(StowageEngine.Deck deck,DeckGeometry geometry,List<StowageEngine.Placement> ps){
        var input=ps.stream().map(StowageEngine.Placement::vehicle).toList();double w=input.stream().mapToDouble(StowageEngine.Vehicle::kg).sum(),mx=ps.stream().mapToDouble(StowageEngine::moment).sum();
        var p=new DynamicPlanner.Plan(deck,new StowageEngine.Result(List.copyOf(ps),List.of(),w,mx));new PlacementValidator().validate(p,0,List.of(),input,geometry);
        return new RecoveryPlanner.Seed(new CasingPlanner.LayoutPlan(p,geometry),input,LoadingGroupPolicy.DEFAULT);
    }
    private static RecoveryPlanner.Seed planFromV66(String scenario,String layout,List<Map<String,String>> summary,List<Map<String,String>> coords,List<StowageEngine.Vehicle> accepted){
        var matches=summary.stream().filter(x->x.get("scenario").equals(scenario)&&x.get("layout_id").equals(layout)&&x.get("validation").equals("PASS")).toList();if(matches.isEmpty())return null;
        var row=matches.getFirst();var widths=doubles(row.get("lane_pattern")).stream().map(Double::intValue).toList();var centers=doubles(row.get("lane_centers_mm"));
        var deck=new StowageEngine.Deck(12175,38670,4500,6000,600,300,175277,widths);int length=V67Archive.length(layout);var geom=new DeckGeometry(centers,V66Fixtures.obstacles(deck,length));var ps=new ArrayList<StowageEngine.Placement>();
        for(var x:coords)if(x.get("scenario").equals(scenario)&&x.get("layout_id").equals(layout)){
            long id=Long.parseLong(x.get("vehicle_id"));var v=accepted.stream().filter(a->a.id()==id).findFirst().orElseThrow();
            if(v.kg()!=Double.parseDouble(x.get("kg"))||v.board()!=Integer.parseInt(x.get("board"))||v.exit()!=Integer.parseInt(x.get("exit")))throw new AssertionError("V66 input mismatch");
            ps.add(new StowageEngine.Placement(v,Integer.parseInt(x.get("lane")),Double.parseDouble(x.get("x_mm")),Double.parseDouble(x.get("z_mm")),Integer.valueOf(x.get("loading_order"))));
        }
        return makeSeed(deck,geom,ps);
    }
    public static void main(String[] args)throws Exception {
        var v65=read(Path.of(args[0],"test-results.csv"));var v65coords=read(Path.of(args[0],"placements.csv"));
        var v66=read(Path.of(args[1],"v65-fixed-comparison.csv"));var v66coords=read(Path.of(args[1],"v65-fixed-placements.csv"));Path out=Path.of(args[2]);int rows=0,dom=0,missing=0;
        try(var fixed=new PrintWriter(Files.newBufferedWriter(out.resolve("v65-fixed-comparison.csv")));var dominance=new PrintWriter(Files.newBufferedWriter(out.resolve("open-dominance.csv")));
            var legs=new PrintWriter(Files.newBufferedWriter(out.resolve("v65-fixed-leg-results.csv")));
            var positions=new PrintWriter(Files.newBufferedWriter(out.resolve("v65-fixed-placement-results.csv")))){
            fixed.println("scenario,profile,cap_ratio,layout_id,wall_gap_mm,strategy,balance_objective,expected_count,expected_ids,budget,actual_candidates,placed_count,placed_ids,voyage_max,voyage_weighted_max,max_abs_mx_kgm,max_abs_mz_kgm,v65_baseline_max_E,v65_baseline_max_Ew,seed_initial,seed_after_v66,incumbent_source,limit_reached,search_status,validation,setup_ms,stage_ms,cumulative_ms,valid_candidates,invalid_candidates,duplicate_candidates,path_validation");
            dominance.println("scenario,objective,casing_layout,vehicle_count,casing_score,open_before_offer,open_after_offer,open_no_worse,validation,open_source,offer_ms");
            legs.println("scenario,profile,layout_id,objective,budget,stop_order,active_ids,active_count,W_kg,Gx_mm,Gz_mm,Ex,Ez,E,Mx_kgm,Mz_kgm,Ewx,Ewz,Ew,reference_weight_kg");
            positions.println("scenario,profile,layout_id,objective,budget,vehicle_id,type,kg,length_mm,width_mm,height_mm,board,exit,lane,x_mm,z_mm,loading_order,candidate_source");
            for(String scenario:List.of("MIXED15","DEMAND_0","DEMAND_1","DEMAND_2","DEMAND_3")){
                var baseline=planFromV65(scenario,v65,v65coords);var input=baseline.inputSnapshot();var baseMetrics=MassWeightedBalanceEvaluator.evaluate(baseline.plan().plan(),175277,0);
                var historical=new LinkedHashMap<String,RecoveryPlanner.Seed>();for(String layout:List.of("CASING_L3000","CASING_L5000","CASING_L7000")){
                    var seed=planFromV66(scenario,layout,v66,v66coords,input);if(seed!=null)historical.put(layout,seed);
                }
                for(var objective:BalanceObjective.values()){
                    RecoveryPlanner.Session openSession=null;RecoveryPlanner.Stage openStage=null;
                    for(int length:new int[]{0,3000,5000,7000}){
                        String layout=length==0?"OPEN":"CASING_L"+length;var deck=V66Fixtures.deck(300,1);var obstacles=V66Fixtures.obstacles(deck,length);
                        var session=new RecoveryPlanner(LoadingGroupPolicy.DEFAULT,175277).begin(deck,0,input,obstacles,PlacementStrategy.AUTO,objective,true,baseline);
                        String initialStatus=session.seedStatus();
                        var old=historical.get(layout);if(old!=null)session.offerSeed(old);
                        String offeredStatus=old==null?"N/A":session.seedStatus();
                        RecoveryPlanner.Stage last=null;
                        for(int budget:new int[]{450,1000,3000,10000}){
                            var stage=session.advance(budget);last=stage;rows++;
                            if(stage.best()==null){missing++;fixed.printf(Locale.ROOT,"%s,PDF_REFERENCE,1.00,%s,300,AUTO,%s,%d,%s,%d,%d,0,\"\",N/A,N/A,N/A,N/A,%.12f,%.12f,%s,%s,%s,%s,%s,NOT_VALIDATED,%.3f,%.3f,%.3f,%d,%d,%d,STRAIGHT_LANE_ONLY%n",scenario,layout,objective,input.size(),V65Replay.csv(ids(baseline.plan())),budget,stage.evaluated(),baseMetrics.centerMax(),baseMetrics.weightedMax(),initialStatus,offeredStatus,stage.source(),stage.limitReached(),stage.status(),stage.setupNanos()/1e6,stage.stageNanos()/1e6,stage.cumulativeNanos()/1e6,stage.valid(),stage.invalid(),stage.duplicate());continue;}
                            var chosen=stage.best();if(!ids(chosen).equals(ids(baseline.plan())))throw new AssertionError("Fixed set changed");new PlacementValidator().validate(chosen.plan(),0,List.of(),input,chosen.geometry());var metrics=MassWeightedBalanceEvaluator.evaluate(chosen.plan(),175277,0);
                            fixed.printf(Locale.ROOT,"%s,PDF_REFERENCE,1.00,%s,300,AUTO,%s,%d,%s,%d,%d,%d,%s,%.12f,%.12f,%.3f,%.3f,%.12f,%.12f,%s,%s,%s,%s,%s,PASS,%.3f,%.3f,%.3f,%d,%d,%d,STRAIGHT_LANE_ONLY%n",scenario,layout,objective,input.size(),V65Replay.csv(ids(baseline.plan())),budget,stage.evaluated(),chosen.plan().result().placements().size(),V65Replay.csv(ids(chosen)),metrics.centerMax(),metrics.weightedMax(),metrics.maxAbsMx(),metrics.maxAbsMz(),baseMetrics.centerMax(),baseMetrics.weightedMax(),initialStatus,offeredStatus,stage.source(),stage.limitReached(),stage.status(),stage.setupNanos()/1e6,stage.stageNanos()/1e6,stage.cumulativeNanos()/1e6,stage.valid(),stage.invalid(),stage.duplicate());
                            for(var segment:metrics.segments()) {
                                String active=chosen.plan().result().placements().stream().filter(p->p.vehicle().exit()>segment.stop()).map(p->p.vehicle().id()).sorted().map(String::valueOf).collect(Collectors.joining("|"));
                                legs.printf(Locale.ROOT,"%s,PDF_REFERENCE,%s,%s,%d,%d,%s,%d,%.3f,%.9f,%.9f,%.12f,%.12f,%.12f,%.3f,%.3f,%.12f,%.12f,%.12f,175277%n",scenario,layout,objective,budget,segment.stop(),V65Replay.csv(active),segment.activeCount(),segment.weightKg(),segment.gxMm(),segment.gzMm(),segment.ex(),segment.ez(),segment.centerScore(),segment.mxKgM(),segment.mzKgM(),segment.weightedX(),segment.weightedZ(),segment.weightedScore());
                            }
                            for(var p:chosen.plan().result().placements()) {
                                var v=p.vehicle();positions.printf(Locale.ROOT,"%s,PDF_REFERENCE,%s,%s,%d,%d,%s,%.3f,%d,%d,%d,%d,%d,%d,%.9f,%.9f,%s,%s%n",scenario,layout,objective,budget,v.id(),v.type(),v.kg(),v.length(),v.width(),v.height(),v.board(),v.exit(),p.lane(),p.x(),p.z(),p.loadingOrder(),stage.source());
                            }
                        }
                        if(length==0){openSession=session;openStage=last;for(var oldCasing:historical.values())openSession.offerSeed(oldCasing);openStage=openSession.advance(10000);}
                        else if(last.best()!=null){
                            var candidate=last.best();double candidateScore=objective==BalanceObjective.CENTER_OFFSET?MassWeightedBalanceEvaluator.evaluate(candidate.plan(),175277,0).centerMax():MassWeightedBalanceEvaluator.evaluate(candidate.plan(),175277,0).weightedMax();
                            double priorScore=objective==BalanceObjective.CENTER_OFFSET?MassWeightedBalanceEvaluator.evaluate(openStage.best().plan(),175277,0).centerMax():MassWeightedBalanceEvaluator.evaluate(openStage.best().plan(),175277,0).weightedMax();
                            long t=System.nanoTime();openSession.offerSeed(new RecoveryPlanner.Seed(candidate,input,LoadingGroupPolicy.DEFAULT));openStage=openSession.advance(10000);double elapsed=(System.nanoTime()-t)/1e6;
                            var om=MassWeightedBalanceEvaluator.evaluate(openStage.best().plan(),175277,0);double after=objective==BalanceObjective.CENTER_OFFSET?om.centerMax():om.weightedMax();
                            if(after>candidateScore+1e-12||after>priorScore+1e-12)throw new AssertionError("OPEN dominance lost");
                            dominance.printf(Locale.ROOT,"%s,%s,%s,%d,%.12f,%.12f,%.12f,true,PASS,%s,%.3f%n",scenario,objective,layout,input.size(),candidateScore,priorScore,after,openStage.source(),elapsed);dom++;
                        }
                    }
                }
                System.out.println("PASS fixed scenario="+scenario+" count="+input.size());System.out.flush();
            }
        }
        System.out.println("TOTAL fixed_rows="+rows+" not_found="+missing+" open_dominance="+dom);
    }
}
