package com.project.rampway.stowage;
import java.nio.file.*;
import java.util.*;

/** Tests physical boundaries, fixed-set contract and simulated candidate-B geometry. */
public final class V681Boundary {
 static int checks;static List<String> evidence=new ArrayList<>();
 static void check(boolean value,String msg){checks++;if(!value)throw new AssertionError(msg);}
 static boolean valid(Runnable r){try{r.run();return true;}catch(IllegalStateException|IllegalArgumentException ex){return false;}}
 static DynamicPlanner.Plan plan(StowageEngine.Deck d,List<StowageEngine.Placement> ps,List<StowageEngine.Rejection> rs){return new DynamicPlanner.Plan(d,new StowageEngine.Result(ps,rs,ps.stream().mapToDouble(p->p.vehicle().kg()).sum(),ps.stream().mapToDouble(StowageEngine::moment).sum()));}
 static void validate(StowageEngine.Deck d,DeckGeometry g,List<StowageEngine.Placement> ps){new PlacementValidator().validate(plan(d,ps,List.of()),0,List.of(),ps.stream().map(StowageEngine.Placement::vehicle).toList(),g);}
 static StowageEngine.Vehicle car(long id,int height){return new StowageEngine.Vehicle(id,VehicleType.SMALL,PriorityType.GENERAL,3595,1595,height,1000,0,4);}
 static void row(String name,double actual,double required,boolean pass){evidence.add(String.format(Locale.ROOT,"SYNTHETIC/%s,0,%s,%.3f,%.3f,%s,boundary test",name,name,actual,required,pass?"PASS":"REJECTED_AS_REQUIRED"));}
 public static void main(String[] args)throws Exception {
  var d=V681Layout.deck(1,List.of(1595));var obs=V681Layout.casing(d);var physical=obs.getFirst().physical();var zone=obs.getFirst().noParking(d);var height=V68Layout.stern(d).getFirst();
  check(d.width()==12800&&d.length()==50200&&height.minZ()==25100,"deck and height");
  check(physical.minZ()==42900&&physical.maxZ()==49900&&zone.minZ()==41900&&zone.maxZ()==50200&&zone.areaSquareMetres()==23.24,"casing");
  check(BalancePolicy.targetZ(d)==28100&&BalancePolicy.xNorm(d)==6400&&BalancePolicy.zNorm(d)==22100,"dynamic balance B");
  var old=V671Layout.deck(175277,List.of(1595));check(BalancePolicy.targetZ(old)==22335&&BalancePolicy.xNorm(old)==6087.5&&BalancePolicy.zNorm(old)==16335&&V68Layout.stern(old).getFirst().minZ()==19335,"dynamic balance legacy");
  double usable=(d.width()-2.0*d.wall())*(d.length()-d.maneuver()-2.0*d.wall())/1e6;
  double geometryArea=usable-(zone.maxX()-zone.minX())*((d.length()-d.wall())-zone.minZ())/1e6;
  check(Math.abs(geometryArea-477.24)<1e-9 && Math.abs((d.width()-1200.0)*(25100-6600.0)/1e6-214.6)<1e-9,"B area and overlap");
  var geometry=new DeckGeometry(List.of(0.0),obs,List.of(height));
  for(int vHeight:new int[]{2999,3000,3001}){var v=car(vHeight,vHeight);var p=new StowageEngine.Placement(v,0,0,30000,1);boolean ok=valid(()->validate(d,geometry,List.of(p)));check(ok==(vHeight<=3000),"height stern "+vHeight);row("HEIGHT_STERN",vHeight,3000,ok);}
  var tall=car(80,3001);for(int edge:new int[]{25100,25101}){var p=new StowageEngine.Placement(tall,0,0,edge-tall.length()/2.0,1);boolean ok=valid(()->validate(d,geometry,List.of(p)));check(ok==(edge==25100),"zone edge");row("HEIGHT_EDGE",edge,25100,ok);}
  var centered=car(83,1400);var centeredPlan=plan(d,List.of(new StowageEngine.Placement(centered,0,0,28100,1)),List.of());
  var centeredScore=MassWeightedBalanceEvaluator.evaluate(centeredPlan,175277,0);check(centeredScore.centerMax()==0 && centeredScore.weightedMax()==0,"target B evaluation");
  var offsetPlan=plan(d,List.of(new StowageEngine.Placement(centered,0,0,39150,1)),List.of());var offset=MassWeightedBalanceEvaluator.evaluate(offsetPlan,175277,0);
  check(Math.abs(offset.centerMax()-.5)<1e-12 && Math.abs(offset.weightedMax()-.5*1000/175277)<1e-12 && Math.abs(offset.maxAbsMz()-11050)<1e-8,"dynamic normalized moment");
  var low=car(81,3000);validate(d,geometry,List.of(new StowageEngine.Placement(low,0,0,25100,1)));checks++;
  for(int v:new int[]{0,-1})check(!valid(()->car(100,v)),"bad height");
  var mixer1=V63Tests.vehicle(501,9,1,0,1);var mixer2=V63Tests.vehicle(502,9,1,0,4);var md=V681Layout.deck(1,List.of(2490));
  var mp=List.of(new StowageEngine.Placement(mixer1,0,0,10757.5,1),new StowageEngine.Placement(mixer2,0,0,19672.5,2));
  for(int available:new int[]{17229,17230,17231,18500}){var hz=new HeightZone("BOUNDARY",-6400,6400,6600+available,50200,3000,"SIMULATED",null,null);var mg=new DeckGeometry(List.of(0.0),V681Layout.casing(md),List.of(hz));boolean ok=valid(()->validate(md,mg,mp));check(ok==(available>=17230),"mixer pair "+available);row("MIXER_AVAILABLE_LENGTH",available,17230,ok);}
  var same1=V63Tests.vehicle(503,9,1,0,4);var same=List.of(new StowageEngine.Placement(same1,0,0,10757.5,1),mp.get(1));validate(md,new DeckGeometry(List.of(0.0),V681Layout.casing(md),V68Layout.stern(md)),same);checks++;
  var reverse=List.of(new StowageEngine.Placement(mixer2,0,0,10757.5,1),new StowageEngine.Placement(mixer1,0,0,19672.5,2));check(!valid(()->validate(md,new DeckGeometry(List.of(0.0),V681Layout.casing(md),V68Layout.stern(md)),reverse)),"exit inversion");
  var groupDeck=V681Layout.deck(1,List.of(2490,2490,2490));var gg=DeckGeometry.centered(groupDeck,V681Layout.casing(groupDeck));var ggHeight=new DeckGeometry(gg.laneCenters(),gg.obstacles(),V68Layout.stern(groupDeck));var mixers=new ArrayList<StowageEngine.Placement>();
  for(int j=0;j<5;j++){int lane=j/2;var v=V63Tests.vehicle(600+j,9,1,0,4);mixers.add(new StowageEngine.Placement(v,lane,ggHeight.laneCenters().get(lane),j%2==0?10757.5:19672.5,j+1));}
  validate(groupDeck,ggHeight,mixers.subList(0,4));checks++;check(!valid(()->validate(groupDeck,ggHeight,mixers)),"mixer five group limit");
  for(int type:new int[]{10,13}){var v=V63Tests.vehicle(700+type,type,1,0,4);var dd=V681Layout.deck(1,List.of(v.width()));var dg=new DeckGeometry(List.of(0.0),V681Layout.casing(dd),V68Layout.stern(dd));var r=new StowageEngine().plan(dd,0,List.of(),List.of(v),dg);check(r.placements().size()==1,"long vehicle open "+v.type());new PlacementValidator().validate(new DynamicPlanner.Plan(dd,r),0,List.of(),List.of(v),dg);checks++;}
  for(int gap:new int[]{300,599,600}){double x=800+gap+low.width()/2.0;var placement=new StowageEngine.Placement(low,0,x,45000,1);var g=new DeckGeometry(List.of(x),obs,V68Layout.stern(d));boolean ok=valid(()->validate(d,g,List.of(placement)));check(ok==(gap>=600),"casing side");row("CASING_SIDE",gap,600,ok);}
  for(int gap:new int[]{999,1000}){var p=new StowageEngine.Placement(low,0,0,physical.minZ()-gap-low.length()/2.0,1);boolean ok=valid(()->validate(d,geometry,List.of(p)));check(ok==(gap>=1000),"stair");row("STAIR_ENTRANCE",gap,1000,ok);}
  for(int gap:new int[]{300,599,600}){double x=-6400+gap+low.width()/2.0;var p=new StowageEngine.Placement(low,0,x,10000,1);boolean ok=valid(()->validate(d,new DeckGeometry(List.of(x),List.of(),V68Layout.stern(d)),List.of(p)));check(ok==(gap>=600),"wall");row("WALL",gap,600,ok);}
  var v2=car(82,1400);var partial=plan(d,List.of(new StowageEngine.Placement(low,0,0,10000,1)),List.of(new StowageEngine.Rejection(v2.id(),"NO_FEASIBLE_LANE")));var partialLayout=new CasingPlanner.LayoutPlan(partial,new DeckGeometry(List.of(0.0),List.of(),V68Layout.stern(d)));var result=FixedSetValidation.verify(List.of(low,v2),partialLayout,0,LoadingGroupPolicy.DEFAULT);
  check(result.geometryPass()&&!result.overallSuccess()&&!result.balanceComparable()&&result.missingIds().contains(v2.id()),"partial fixed status");
  var offPlacement=new StowageEngine.Placement(tall,0,0,30000,1);var offPlan=new CasingPlanner.LayoutPlan(plan(d,List.of(offPlacement),List.of()),new DeckGeometry(List.of(0.0),obs));
  var offSeed=new RecoveryPlanner.Seed(offPlan,List.of(tall),LoadingGroupPolicy.DEFAULT);
  var withHeight=new RecoveryPlanner(LoadingGroupPolicy.DEFAULT,175277).begin(d,0,List.of(tall),obs,PlacementStrategy.AUTO,BalanceObjective.CENTER_OFFSET,true,offSeed);
  check(withHeight.seedStatus().startsWith("REJECTED"),"height-off seed rejected on B");
  var repaired=withHeight.advance(100);check(repaired.best()!=null && repaired.best().geometry().allowsHeight(repaired.best().plan().result().placements().getFirst()),"B seed repair validated");
  var legacyPlacement=new StowageEngine.Placement(low,0,0,10000,1);
  var legacyPlan=new CasingPlanner.LayoutPlan(plan(old,List.of(legacyPlacement),List.of()),DeckGeometry.centered(old,List.of()));
  var legacySeed=new RecoveryPlanner.Seed(legacyPlan,List.of(low),LoadingGroupPolicy.DEFAULT);
  check(!valid(()->new RecoveryPlanner(LoadingGroupPolicy.DEFAULT,175277).begin(d,0,List.of(low),obs,PlacementStrategy.AUTO,BalanceObjective.CENTER_OFFSET,true,legacySeed)),"cross deck seed rejected");
  var many=V67Archive.requested("CAP_SMALL_60",1);var broad=V681Layout.deck(1,List.of(1835,1835,1835));long required=many.getLast().id();var s=new RecoveryPlanner(LoadingGroupPolicy.DEFAULT,175277).begin(broad,0,many,V681Layout.casing(broad),PlacementStrategy.AUTO,BalanceObjective.CENTER_OFFSET,false,null,V68Layout.stern(broad),Set.of(required));var chosen=s.advance(450);check(chosen.best()!=null&&chosen.best().plan().result().placements().stream().anyMatch(p->p.vehicle().id()==required),"required ID preserved");
  var infeasible=new RecoveryPlanner(LoadingGroupPolicy.DEFAULT,175277).begin(broad,0,List.of(mixer1,mixer2),V681Layout.casing(broad),PlacementStrategy.AUTO,BalanceObjective.CENTER_OFFSET,true,null,V68Layout.stern(broad));var full=infeasible.advance(450);if(full.best()!=null)check(FixedSetValidation.verify(List.of(mixer1,mixer2),full.best(),0,LoadingGroupPolicy.DEFAULT).overallSuccess(),"fixed completeness");
  var fiveInput=mixers.stream().map(StowageEngine.Placement::vehicle).toList();
  var impossible=new RecoveryPlanner(LoadingGroupPolicy.DEFAULT,175277).begin(groupDeck,0,fiveInput,V681Layout.casing(groupDeck),PlacementStrategy.AUTO,BalanceObjective.CENTER_OFFSET,true,null);
  var incomplete=impossible.advance(450);check(incomplete.best()==null && (incomplete.status().equals("SEARCH_LIMIT_NO_FULL_SET")||incomplete.status().equals("NO_FULL_SET")),"no partial fixed success");
  var mandatory=fiveInput.stream().map(StowageEngine.Vehicle::id).collect(java.util.stream.Collectors.toSet());
  var requiredAdmission=new RecoveryPlanner(LoadingGroupPolicy.DEFAULT,175277).begin(groupDeck,0,fiveInput,V681Layout.casing(groupDeck),PlacementStrategy.AUTO,BalanceObjective.CENTER_OFFSET,false,null,V68Layout.stern(groupDeck),mandatory);
  check(requiredAdmission.advance(450).best()==null,"infeasible required admission cannot silently exclude");
  Files.write(Path.of(args[0]),evidence);System.out.println("PASS V681 boundary assertions="+checks+" mixer_pair_group fixed_contract required_id=PASS");
 }
}
