package com.project.rampway.stowage;

import java.io.PrintWriter;
import java.nio.file.*;
import java.util.*;
import java.util.stream.Collectors;

/** Reproducible actual engine experiments, using the same fixtures across virtual decks. */
public final class V681Experiment {
 static final double REF=175277;
 static final List<String> SCENARIOS=List.of("CAP_SMALL_36","CAP_MEDIUM_31","CAP_LARGE_21","CAP_SMALL_60","CAP_MEDIUM_45","CAP_LARGE_40","CAP_SMALL_60_VAR","CAP_MEDIUM_45_VAR","CAP_LARGE_40_VAR","MIXED15","DEMAND_0","DEMAND_1","DEMAND_2","DEMAND_3","DEMAND_4","DEMAND_5","DEMAND_6");
 static final Set<String> STAGED=Set.of("CAP_SMALL_36","CAP_MEDIUM_31","CAP_LARGE_21","CAP_SMALL_60","CAP_MEDIUM_45","CAP_LARGE_40","MIXED15","DEMAND_0","DEMAND_1","DEMAND_2");
 static PrintWriter summary,budgets,positions,lanes,legs,heights,clearance,fixed,balance;
 static int validated,failedFixed;
 static String q(Object x){return "\""+String.valueOf(x).replace("\"","\"\"")+"\"";}
 static String ids(CasingPlanner.LayoutPlan p){return p==null?"":p.plan().result().placements().stream().map(x->x.vehicle().id()).sorted().map(String::valueOf).collect(Collectors.joining("|"));}
 static String ids(Set<Long> s){return s.stream().sorted().map(String::valueOf).collect(Collectors.joining("|"));}
 static StowageEngine.Deck deck(String model,double cap){return model.startsWith("LEGACY")?V671Layout.deck(REF*cap,List.of(1835,1835,1835)):V681Layout.deck(cap,List.of(1835,1835,1835));}
 static List<HeightZone> zones(String model,StowageEngine.Deck d){return model.endsWith("HEIGHT_OFF")?V68Layout.heightOff():V68Layout.stern(d);}
 static RecoveryPlanner.Session start(String model,int profile,String scenario,boolean fixedSet,BalanceObjective objective){var d=deck(model,1);return new RecoveryPlanner(LoadingGroupPolicy.DEFAULT,REF).begin(d,0,input(scenario,profile),V671Layout.defaultCasing(d),PlacementStrategy.AUTO,objective,fixedSet,null,zones(model,d));}
 static List<StowageEngine.Vehicle> input(String scenario,int profile){
  if(scenario.equals("FIXED9"))return V63Tests.fixed9(profile);
  if(scenario.endsWith("_VAR")){String[] parts=scenario.split("_");int[] counts=new int[15];counts[switch(parts[1]){case "SMALL"->0;case "MEDIUM"->1;default->2;}]=Integer.parseInt(parts[2]);return V63Tests.repeat(counts,profile,false);}
  return V67Archive.requested(scenario,profile);
 }
 static String key(String model,int prof,String scenario,String phase,String objective){return String.join("/",model,V63Tests.profile(prof),scenario,phase,objective);}
 static void budget(String model,int profile,String scenario,RecoveryPlanner.Stage s,RecoveryPlanner.Stage prev,double wall){
  var p=s.best();var m=p==null?null:MassWeightedBalanceEvaluator.evaluate(p.plan(),REF,0);
  if(prev!=null&&prev.best()!=null){if(p==null||p.plan().result().placements().size()<prev.best().plan().result().placements().size())throw new AssertionError("budget count regressed");if(ids(p).equals(ids(prev.best()))){var before=MassWeightedBalanceEvaluator.evaluate(prev.best().plan(),REF,0);if(m.centerMax()>before.centerMax()+1e-10)throw new AssertionError("budget score regressed");}}
  budgets.printf(Locale.ROOT,"%s,%s,%s,ADMISSION,AUTO,CENTER_OFFSET,%d,%d,%d,%s,%d,%s,%s,%s,%s,%.3f,%.3f,%.3f,%.3f,%.3f,%s%n",model,V63Tests.profile(profile),scenario,s.budget(),s.evaluated(),s.evaluated()-(prev==null?0:prev.evaluated()),s.status(),p==null?0:p.plan().result().placements().size(),q(ids(p)),m==null?"N/A":Double.toString(m.centerMax()),m==null?"N/A":Double.toString(m.weightedMax()),s.seedStatus(),s.setupNanos()/1e6,s.stageNanos()/1e6,s.cumulativeNanos()/1e6,s.validationNanos()/1e6,wall,s.limitReached());
 }
 static void emit(String model,int profile,String scenario,String phase,BalanceObjective objective,List<StowageEngine.Vehicle> expected,CasingPlanner.LayoutPlan lp,String status,int calls,long setup,long search,long validation,double wall){
  var verified=FixedSetValidation.verify(expected,lp,0,LoadingGroupPolicy.DEFAULT);boolean isFixed=phase.equals("FIXED_SET");
  if(isFixed){fixed.printf("%s,%s,%s,%s,%d,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s%n",model,V63Tests.profile(profile),scenario,objective,expected.size(),q(ids(verified.expectedIds())),q(ids(verified.placedIds())),q(ids(verified.missingIds())),q(ids(verified.extraIds())),q(ids(verified.duplicateIds())),verified.geometryPass()?"PASS":"NOT_VALIDATED",verified.status(),verified.overallSuccess(),verified.balanceComparable(),status);if(!verified.overallSuccess())failedFixed++;}
  if(lp==null){summary.printf(Locale.ROOT,"%s,%s,%s,%s,AUTO,%s,%d,0,\"\",\"\",N/A,N/A,N/A,N/A,N/A,N/A,N/A,N/A,%d,%s,NOT_VALIDATED,%s,false,false,%.3f,%.3f,%.3f,%.3f%n",model,V63Tests.profile(profile),scenario,phase,objective,expected.size(),calls,status,isFixed?status:"N/A",setup/1e6,search/1e6,validation/1e6,wall);return;}
  new PlacementValidator().validate(lp.plan(),0,List.of(),expected,lp.geometry());
  if(!lp.geometry().heightZones().isEmpty()) {
   var off=new DeckGeometry(lp.geometry().laneCenters(),lp.geometry().obstacles(),List.of());
   new PlacementValidator().validate(lp.plan(),0,List.of(),expected,off);
  }
  if(isFixed&&!verified.overallSuccess())throw new AssertionError("partial fixed set marked success");
  var plan=lp.plan();var d=plan.deck();var ps=plan.result().placements();var m=MassWeightedBalanceEvaluator.evaluate(plan,REF,0);
  String rejected=plan.result().rejected().stream().map(x->x.id()+":"+x.reason()).collect(Collectors.joining("|"));
  summary.printf(Locale.ROOT,"%s,%s,%s,%s,AUTO,%s,%d,%d,%s,%s,%.3f,%.12f,%.12f,%.12f,%.12f,%.3f,%.3f,%.3f,%d,%s,PASS,%s,%s,%s,%.3f,%.3f,%.3f,%.3f%n",model,V63Tests.profile(profile),scenario,phase,objective,expected.size(),ps.size(),q(ids(lp)),q(rejected),plan.result().kg(),m.centerMax(),m.centerMean(),m.weightedMax(),m.weightedMean(),m.maxAbsMx(),m.maxAbsMz(),BalancePolicy.targetZ(d),calls,status,isFixed?verified.status():"N/A",isFixed?verified.overallSuccess():"true",isFixed?verified.balanceComparable():"N/A",setup/1e6,search/1e6,validation/1e6,wall);
  String k=key(model,profile,scenario,phase,objective.toString());V67Matrix.auditTo(clearance,k,lp);
  for(var p:ps){var v=p.vehicle();positions.printf(Locale.ROOT,"%s,%s,%s,%s,%s,%d,%s,%d,%d,%d,%.3f,%d,%d,%d,%.6f,%.6f,%s,false%n",model,V63Tests.profile(profile),scenario,phase,objective,v.id(),v.type(),v.length(),v.width(),v.height(),v.kg(),v.board(),v.exit(),p.lane(),p.x(),p.z(),p.loadingOrder());
   for(var z:lp.geometry().heightZones()){boolean overlap=z.overlaps(p.x(),p.z(),v.width(),v.length());if(overlap&&v.height()>z.maxVehicleHeightMm())throw new AssertionError("height violation");heights.printf(Locale.ROOT,"%s,%d,%d,%s,%d,%.3f,%.3f,%.3f,%.3f,%s,PASS,PASS%n",q(k),v.id(),v.height(),z.id(),z.maxVehicleHeightMm(),p.x()-v.width()/2.0,p.x()+v.width()/2.0,p.z()-v.length()/2.0,p.z()+v.length()/2.0,overlap);}}
  for(int i=0;i<d.lanes();i++){double x=lp.geometry().laneCenters().get(i);lanes.printf(Locale.ROOT,"%s,%s,%s,%s,%s,%d,%.3f,%.3f,%.3f%n",model,V63Tests.profile(profile),scenario,phase,objective,i,x,d.laneWidth(i),lp.geometry().accessibleEnd(d,x,d.laneWidth(i)));}
  for(var x:m.segments())legs.printf(Locale.ROOT,"%s,%s,%s,%s,%s,%d,%d,%.3f,%.6f,%.6f,%.12f,%.12f,%.12f,%.3f,%.3f,%.12f,%.3f,%.3f,%.3f,%.3f%n",model,V63Tests.profile(profile),scenario,phase,objective,x.stop(),x.activeCount(),x.weightKg(),x.gxMm(),x.gzMm(),x.ex(),x.ez(),x.centerScore(),x.mxKgM(),x.mzKgM(),x.weightedScore(),BalancePolicy.targetZ(d),BalancePolicy.xNorm(d),BalancePolicy.zNorm(d),REF);
  validated++;
 }
 public static void main(String[] args)throws Exception{
  Path out=Path.of(args[0]);Files.createDirectories(out);
  try(var a=new PrintWriter(Files.newBufferedWriter(out.resolve("test-results.csv")));var b=new PrintWriter(Files.newBufferedWriter(out.resolve("search-budget-results.csv")));var c=new PrintWriter(Files.newBufferedWriter(out.resolve("placement-results.csv")));var d=new PrintWriter(Files.newBufferedWriter(out.resolve("lane-results.csv")));var e=new PrintWriter(Files.newBufferedWriter(out.resolve("leg-results.csv")));var f=new PrintWriter(Files.newBufferedWriter(out.resolve("height-validation.csv")));var g=new PrintWriter(Files.newBufferedWriter(out.resolve("clearance-validation.csv")));var h=new PrintWriter(Files.newBufferedWriter(out.resolve("fixed-set-validation.csv")));var i=new PrintWriter(Files.newBufferedWriter(out.resolve("balance-comparison.csv")))){
   summary=a;budgets=b;positions=c;lanes=d;legs=e;heights=f;clearance=g;fixed=h;balance=i;
   summary.println("layout_id,profile,scenario,phase,strategy,objective,input_count,placed_count,placed_ids,rejections,loaded_kg,E_max,E_mean,Ew_max,Ew_mean,max_abs_Mx_kgm,max_abs_Mz_kgm,target_z_mm,engine_calls,termination,geometry_status,fixed_set_status,overall_success,balance_comparable,setup_ms,search_ms,validation_ms,wall_ms");
   budgets.println("layout_id,profile,scenario,phase,strategy,objective,target_budget,engine_calls,stage_calls,termination,placed_count,placed_ids,E_max,Ew_max,seed_status,setup_ms,stage_ms,cumulative_ms,validation_ms,wall_ms,limit_reached");
   positions.println("layout_id,profile,scenario,phase,objective,vehicle_id,type,length_mm,width_mm,height_mm,kg,board,exit,lane,x_mm,z_mm,loading_order,fixed");
   lanes.println("layout_id,profile,scenario,phase,objective,lane,x_mm,width_mm,accessible_z_end_mm");
   legs.println("layout_id,profile,scenario,phase,objective,stop_order,active_count,W_kg,Gx_mm,Gz_mm,Ex,Ez,E,Mx_kgm,Mz_kgm,Ew,target_z_mm,x_norm_mm,z_norm_mm,reference_weight_kg");
   heights.println("case_key,vehicle_id,height_mm,zone_id,max_height_mm,min_x_mm,max_x_mm,min_z_mm,max_z_mm,overlap,expected,actual");
   clearance.println("case_key,vehicle_id,relation,actual_mm,required_mm,status,note");
   fixed.println("layout_id,profile,scenario,objective,expected_count,expected_ids,placed_ids,missing_ids,extra_ids,duplicate_ids,geometry_status,fixed_set_status,overall_success,balance_comparable,search_status");
   balance.println("layout_id,profile,scenario,objective,vehicle_ids,before_E,after_E,before_Ew,after_Ew,before_max_Mx,after_max_Mx,before_max_Mz,after_max_Mz,refinement_proposals,refinement_ms,same_vehicle_set,validation");
   for(String model:List.of("LEGACY_DECK_50","DECK_B_HEIGHT_OFF","DECK_B"))for(int profile=0;profile<2;profile++)for(String scenario:SCENARIOS){
    var input=input(scenario,profile);long start=System.nanoTime();var session=start(model,profile,scenario,false,BalanceObjective.CENTER_OFFSET);RecoveryPlanner.Stage prev=null;
    int[] stages=STAGED.contains(scenario)?new int[]{450,1000,3000,10000}:new int[]{450};
    for(int limit:stages){var s=session.advance(limit);budget(model,profile,scenario,s,prev,(System.nanoTime()-start)/1e6);prev=s;}
    emit(model,profile,scenario,"ADMISSION",BalanceObjective.CENTER_OFFSET,input,prev.best(),prev.status(),prev.evaluated(),prev.setupNanos(),prev.cumulativeNanos(),prev.validationNanos(),(System.nanoTime()-start)/1e6);
    System.out.println("PASS "+model+" "+V63Tests.profile(profile)+" "+scenario+" count="+(prev.best()==null?0:prev.best().plan().result().placements().size()));System.out.flush();
   }
   for(String model:List.of("LEGACY_DECK_50","DECK_B_HEIGHT_OFF","DECK_B"))for(int profile=0;profile<2;profile++)for(String scenario:List.of("DEMAND_2","FIXED9")){
    var requested=input(scenario,profile);long start=System.nanoTime();var s=start(model,profile,scenario,true,BalanceObjective.CENTER_OFFSET);var admitted=s.advance(10000);
    if(admitted.best()==null){for(var objective:BalanceObjective.values())emit(model,profile,scenario,"FIXED_SET",objective,requested,null,admitted.status(),admitted.evaluated(),admitted.setupNanos(),admitted.cumulativeNanos(),admitted.validationNanos(),(System.nanoTime()-start)/1e6);continue;}
    for(var objective:BalanceObjective.values()){
     var locked=s.lockSelected(objective);var stage=locked.advance(1000);var old=stage.best();var before=MassWeightedBalanceEvaluator.evaluate(old.plan(),REF,0);String beforeIds=ids(old);var refined=locked.refineSelected(250,5,50000);var result=refined.best();var after=MassWeightedBalanceEvaluator.evaluate(result.plan(),REF,0);
     if(!ids(result).equals(beforeIds))throw new AssertionError("fixed IDs changed");
     if(objective==BalanceObjective.MASS_WEIGHTED_MOMENT&&after.weightedMax()>before.weightedMax()+1e-10)throw new AssertionError("Ew regressed");
     if(objective==BalanceObjective.CENTER_OFFSET&&after.centerMax()>before.centerMax()+1e-10)throw new AssertionError("E regressed");
     balance.printf(Locale.ROOT,"%s,%s,%s,%s,%s,%.12f,%.12f,%.12f,%.12f,%.3f,%.3f,%.3f,%.3f,%d,%.3f,true,PASS%n",model,V63Tests.profile(profile),scenario,objective,q(ids(result)),before.centerMax(),after.centerMax(),before.weightedMax(),after.weightedMax(),before.maxAbsMx(),after.maxAbsMx(),before.maxAbsMz(),after.maxAbsMz(),refined.evaluated(),refined.elapsedNanos()/1e6);
     emit(model,profile,scenario,"FIXED_SET",objective,requested,result,stage.status(),stage.evaluated(),stage.setupNanos(),stage.cumulativeNanos(),stage.validationNanos(),(System.nanoTime()-start)/1e6);
    }
   }
   // DEMAND_6 has the same vehicle mix as MIXED15 but distinct fixture IDs.
   for(int profile=0;profile<2;profile++){
    String model="DECK_B",scenario="DEMAND_6";long started=System.nanoTime();
    var admission=start(model,profile,scenario,false,BalanceObjective.CENTER_OFFSET);var selected=admission.advance(450);
    if(selected.best()==null)throw new AssertionError("DEMAND_6 admission missing");
    var requested=selected.best().plan().result().placements().stream().map(StowageEngine.Placement::vehicle).toList();
    for(var objective:BalanceObjective.values()){
     var locked=admission.lockSelected(objective);var stage=locked.advance(1000);var before=MassWeightedBalanceEvaluator.evaluate(stage.best().plan(),REF,0);
     String selectedIds=ids(stage.best());var refined=locked.refineSelected(250,5,50000);var result=refined.best();var after=MassWeightedBalanceEvaluator.evaluate(result.plan(),REF,0);
     if(!ids(result).equals(selectedIds))throw new AssertionError("DEMAND_6 ID changed");
     if(objective==BalanceObjective.MASS_WEIGHTED_MOMENT && after.weightedMax()>before.weightedMax()+1e-10)throw new AssertionError("Ew regressed");
     if(objective==BalanceObjective.CENTER_OFFSET && after.centerMax()>before.centerMax()+1e-10)throw new AssertionError("E regressed");
     balance.printf(Locale.ROOT,"%s,%s,%s,%s,%s,%.12f,%.12f,%.12f,%.12f,%.3f,%.3f,%.3f,%.3f,%d,%.3f,true,PASS%n",model,V63Tests.profile(profile),scenario,objective,q(ids(result)),before.centerMax(),after.centerMax(),before.weightedMax(),after.weightedMax(),before.maxAbsMx(),after.maxAbsMx(),before.maxAbsMz(),after.maxAbsMz(),refined.evaluated(),refined.elapsedNanos()/1e6);
     emit(model,profile,scenario,"FIXED_SET",objective,requested,result,stage.status(),stage.evaluated(),stage.setupNanos(),stage.cumulativeNanos(),stage.validationNanos(),(System.nanoTime()-started)/1e6);
    }
   }
  }
  System.out.println("PASS experiments validated="+validated+" fixed_not_found="+failedFixed);
 }
}
