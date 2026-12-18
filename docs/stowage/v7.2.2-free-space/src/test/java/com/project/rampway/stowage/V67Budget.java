package com.project.rampway.stowage;

import java.io.PrintWriter;
import java.nio.file.*;
import java.util.*;
import java.util.stream.Collectors;

/** 동일한 엔진 호출 단위의 누적 예산, warm start 및 고정 집합을 비교한다. */
public final class V67Budget {
    static String q(Object x){return "\""+String.valueOf(x).replace("\"","\"\"")+"\"";}
    static String name(String shortName){return switch(shortName){case "CAP_SMALL"->"CAP_SMALL_36";case "CAP_MEDIUM"->"CAP_MEDIUM_31";case "CAP_LARGE"->"CAP_LARGE_21";default->shortName;};}
    static String ids(CasingPlanner.LayoutPlan lp){return lp==null?"":lp.plan().result().placements().stream().map(p->p.vehicle().id()).sorted().map(String::valueOf).collect(Collectors.joining("|"));}
    static void write(PrintWriter out,String scenario,int profile,int len,String phase,String mode,BalanceObjective objective,
                      RecoveryPlanner.Stage previous,CasingPlanner.LayoutPlan initialBest,RecoveryPlanner.Stage s){
        var plan=s.best()==null?null:s.best().plan();var m=plan==null?null:MassWeightedBalanceEvaluator.evaluate(plan,V63Tests.BUDGET,0);
        var beforePlan=previous==null?initialBest:previous.best();
        int before=beforePlan==null?0:beforePlan.plan().result().placements().size();
        int placed=plan==null?0:plan.result().placements().size();
        out.printf(Locale.ROOT,"%s,%s,%s,300,1.00,%s,%s,AUTO,%s,%d,%d,%d,%d,%s,%d,%s,%s,%s,%d,%s,%s,%s,%s,%s,%.3f,%.3f,%.3f,%.3f,%d,%d,%d,%s,%s,NOT_SET%n",
                scenario,V63Tests.profile(profile),len==0?"OPEN":"CASING_L5000",phase,mode,objective,s.budget(),s.evaluated(),s.evaluated()-(previous==null?0:previous.evaluated()),before,q(ids(beforePlan)),placed,q(ids(s.best())),s.seedStatus(),s.source(),plan==null?0:plan.result().rejected().size(),
                m==null?"N/A":Double.toString(m.centerMax()),m==null?"N/A":Double.toString(m.weightedMax()),m==null?"N/A":Double.toString(m.maxAbsMx()),m==null?"N/A":Double.toString(m.maxAbsMz()),
                plan==null?"NOT_VALIDATED":"PASS",s.setupNanos()/1e6,s.stageNanos()/1e6,s.cumulativeNanos()/1e6,s.validationNanos()/1e6,s.valid(),s.invalid(),s.duplicate(),s.limitReached(),s.status());
        out.flush();
    }
    public static void main(String[] args)throws Exception {
        var archive=new V67Archive(Path.of(args[0]));Path out=Path.of(args[1]);int cases=0,assertions=0;
        try(var writer=new PrintWriter(Files.newBufferedWriter(out.resolve("search-budget-results.csv")))) {
            writer.println("scenario,profile,layout_id,wall_gap_mm,cap_ratio,phase,mode,strategy,balance_objective,target_budget,cumulative_engine_calls,stage_engine_calls,previous_placed,previous_placed_ids,placed_count,placed_ids,seed_status,incumbent_source,rejected_count,voyage_max,voyage_weighted_max,max_abs_mx_kgm,max_abs_mz_kgm,validation,setup_ms,stage_ms,cumulative_search_ms,cumulative_validation_ms,valid_candidates,invalid_candidates,duplicate_candidates,limit_reached,termination,time_limit");
            for(int profile=0;profile<2;profile++)for(String shortName:List.of("CAP_SMALL","CAP_MEDIUM","CAP_LARGE","DEMAND_0","DEMAND_1","DEMAND_2"))for(int len:new int[]{0,5000})for(boolean warm:new boolean[]{false,true}) {
                String scenario=name(shortName);var key=new V67Archive.Key(scenario,V63Tests.profile(profile),"1.00",len==0?"OPEN":"CASING_L5000","300","ADMISSION","AUTO","CENTER_OFFSET");
                var input=archive.input(key);var seed=warm?archive.seed(key,input):null;var deck=V66Fixtures.deck(300,1);var obs=V66Fixtures.obstacles(deck,len);
                var session=new RecoveryPlanner(LoadingGroupPolicy.DEFAULT,V63Tests.BUDGET).begin(deck,0,input,obs,PlacementStrategy.AUTO,BalanceObjective.CENTER_OFFSET,false,seed);
                RecoveryPlanner.Stage previous=null;
                for(int budget:new int[]{450,1000,3000,10000}){
                    var stage=session.advance(budget);write(writer,scenario,profile,len,"ADMISSION",warm?"V66_SEED":"SEARCH_ONLY",BalanceObjective.CENTER_OFFSET,previous,seed==null?null:seed.plan(),stage);
                    if(seed!=null){if(stage.best()==null||stage.best().plan().result().placements().size()<seed.plan().plan().result().placements().size())throw new AssertionError("seed capacity regression");assertions++;}
                    if(previous!=null&&previous.best()!=null&&stage.best().plan().result().placements().size()<previous.best().plan().result().placements().size())throw new AssertionError("budget regression");
                    if(!warm&&profile==1&&len==0&&budget==450){int target=switch(shortName){case "CAP_SMALL"->35;case "CAP_MEDIUM"->30;case "CAP_LARGE"->20;case "DEMAND_0"->26;case "DEMAND_1"->23;default->16;};if(stage.best().plan().result().placements().size()<target)throw new AssertionError("OPEN recovery "+scenario);assertions++;}
                    previous=stage;
                }
                if(!warm&&profile==1&&shortName.startsWith("DEMAND_")){
                    String lockedIds=ids(previous.best());
                    for(var objective:BalanceObjective.values()){
                        var locked=session.lockSelected(objective);RecoveryPlanner.Stage before=null;
                        for(int budget:new int[]{450,1000,3000,10000}){
                            var stage=locked.advance(budget);write(writer,scenario,profile,len,"FIXED_SET","LOCKED_AFTER_ADMISSION",objective,before,previous.best(),stage);
                            if(stage.best()==null||!ids(stage.best()).equals(lockedIds))throw new AssertionError("locked IDs changed");
                            if(before!=null){var am=MassWeightedBalanceEvaluator.evaluate(stage.best().plan(),V63Tests.BUDGET,0);var bm=MassWeightedBalanceEvaluator.evaluate(before.best().plan(),V63Tests.BUDGET,0);
                                if(objective==BalanceObjective.MASS_WEIGHTED_MOMENT&&am.weightedMax()>bm.weightedMax()+1e-12)throw new AssertionError("Ew regressed");
                                if(objective==BalanceObjective.CENTER_OFFSET&&am.centerMax()>bm.centerMax()+1e-12)throw new AssertionError("E regressed");}
                            assertions++;before=stage;
                        }
                    }
                }
                cases++;if(cases%12==0){System.out.println("PASS budget cases="+cases);System.out.flush();}
            }
        }
        System.out.println("PASS staged cases="+cases+" assertions="+assertions);
    }
}
