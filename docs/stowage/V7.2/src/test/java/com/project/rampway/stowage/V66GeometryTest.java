package com.project.rampway.stowage;
import java.util.*;

/** 방향별 간격, 직선 접근 및 수동 34대 기하 후보를 검증한다. */
public final class V66GeometryTest {
    static int checks=0;
    static void check(boolean b,String name){checks++;if(!b)throw new AssertionError(name);}
    static void near(double a,double b,String name){check(Math.abs(a-b)<1e-8,name+" "+a+" "+b);}
    static void reject(Runnable r,String name){try{r.run();throw new AssertionError("accepted "+name);}catch(IllegalStateException|IllegalArgumentException expected){checks++;}}
    static StowageEngine.Vehicle small(long id,int exit){return V63Tests.vehicle(id,0,0,0,exit);}
    static DynamicPlanner.Plan plan(StowageEngine.Deck d,List<StowageEngine.Placement> ps){double w=ps.stream().mapToDouble(p->p.vehicle().kg()).sum(),mx=ps.stream().mapToDouble(StowageEngine::moment).sum();return new DynamicPlanner.Plan(d,new StowageEngine.Result(List.copyOf(ps),List.of(),w,mx));}
    static void validate(StowageEngine.Deck d,DeckGeometry g,List<StowageEngine.Placement> ps){new PlacementValidator().validate(plan(d,ps),0,List.of(),ps.stream().map(StowageEngine.Placement::vehicle).toList(),g);}
    public static void main(String[] args){
        var base=V66Fixtures.deck(300,1);
        for(int length:new int[]{3000,5000,7000}) {
            var obs=V66Fixtures.obstacles(base,length);var rect=obs.getFirst().noParking(base);var p=obs.getFirst().physical();
            near(p.minX(),-800,"physical x");near(p.maxX(),800,"physical x");near(p.maxZ(),38370,"physical stern");
            near(rect.minX(),-1400,"zone x");near(rect.maxX(),1400,"zone x");near(rect.minZ(),38370-length-1000,"entry");near(rect.maxZ(),38670,"clip");
            near(rect.areaSquareMetres(),2.8*(length/1000.0+1.3),"area");
        }
        var obs=V66Fixtures.obstacles(base,5000);var zone=obs.getFirst().noParking(base);
        near(DeckGeometry.centered(base,List.of()).noParkingUnionArea(base),0,"open no obstacle");
        var duplicateShape=new DeckObstacle("OTHER",DeckObstacle.Type.CASING,obs.getFirst().physical(),obs.getFirst().clearance());
        near(DeckGeometry.centered(base,List.of(obs.getFirst(),duplicateShape)).noParkingUnionArea(base),17.64,"union");
        reject(()->DeckGeometry.centered(base,List.of(obs.getFirst(),obs.getFirst())).validateFor(base),"duplicate ID");
        var one=new StowageEngine.Deck(base.width(),base.length(),base.height(),base.maneuver(),base.gap(),300,base.maxKg(),List.of(1595));
        var v=small(1,4);double half=v.length()/2.0;
        var centerGeometry=new DeckGeometry(List.of(0.0),obs);
        var entryExact=new StowageEngine.Placement(v,0,0,zone.minZ()-half,1);
        validate(one,centerGeometry,List.of(entryExact));checks++;
        reject(()->validate(one,centerGeometry,List.of(new StowageEngine.Placement(v,0,0,zone.minZ()-half+1,1))),"entry 999");
        reject(()->validate(one,centerGeometry,List.of(new StowageEngine.Placement(v,0,0,zone.minZ()-half+400,1))),"entry 600");
        double side=zone.maxX()+v.width()/2.0;
        var sideExact=new StowageEngine.Placement(v,0,side,35000,1);
        validate(one,new DeckGeometry(List.of(side),obs),List.of(sideExact));checks++;
        reject(()->validate(one,new DeckGeometry(List.of(side-1),obs),List.of(new StowageEngine.Placement(v,0,side-1,35000,1))),"side 599");
        var narrowVehicle=new StowageEngine.Vehicle(21,VehicleType.SMALL,PriorityType.GENERAL,3595,1200,1460,1300,0,4);
        var narrow=new StowageEngine.Placement(narrowVehicle,0,2000,35000,1);
        validate(one,new DeckGeometry(List.of(2000.0),obs),List.of(narrow));checks++;
        var wide=new StowageEngine.Placement(v,0,2000,35000,1);
        reject(()->validate(one,new DeckGeometry(List.of(2000.0),obs),List.of(wide)),"actual width");
        reject(()->validate(one,centerGeometry,List.of(new StowageEngine.Placement(v,0,0,35000,1))),"physical collision");
        var interior=new DeckObstacle("INTERIOR",DeckObstacle.Type.CASING,new DeckObstacle.Rectangle(-800,800,15000,18000),new DeckObstacle.Clearance(600,600,1000));
        var rear=interior.noParking(one);
        var rearTouch=new StowageEngine.Placement(v,0,0,rear.maxZ()+half,1);
        var rearIntrude=new StowageEngine.Placement(v,0,0,rear.maxZ()+half-1,1);
        check(!PlacementValidator.overlapsNoParking(rearTouch,rear),"rear 600 exact");
        check(PlacementValidator.overlapsNoParking(rearIntrude,rear),"rear 599");
        reject(()->validate(one,new DeckGeometry(List.of(0.0),List.of(interior)),List.of(rearTouch)),"isolated interval");
        for(int wall:new int[]{300,600}){
            var d=new StowageEngine.Deck(base.width(),base.length(),base.height(),base.maneuver(),base.gap(),wall,base.maxKg(),List.of(1595));
            double x=-d.width()/2.0+wall+v.width()/2.0;
            validate(d,new DeckGeometry(List.of(x),List.of()),List.of(new StowageEngine.Placement(v,0,x,10000,1)));checks++;
            reject(()->validate(d,new DeckGeometry(List.of(x-1),List.of()),List.of(new StowageEngine.Placement(v,0,x-1,10000,1))),"wall");
        }
        double xNear=2195, xGood=2197.5;
        check(PlacementValidator.overlapsNoParking(new StowageEngine.Placement(v,1,xNear,35000,1),zone),"2.5mm violation");
        check(!PlacementValidator.overlapsNoParking(new StowageEngine.Placement(v,1,xGood,35000,1),zone),"shift exact");
        var deck5=new StowageEngine.Deck(base.width(),base.length(),base.height(),base.maneuver(),base.gap(),300,base.maxKg(),List.of(1595,1595,1595,1595,1595));
        var geometry=new DeckGeometry(List.of(-4392.5,-2197.5,0.0,2197.5,4392.5),obs);
        var placements=new ArrayList<StowageEngine.Placement>();long id=1000;
        for(int lane=0;lane<5;lane++){int n=lane==2?6:7;double end=lane==2?zone.minZ():deck5.length()-deck5.wall();
            for(int i=0;i<n;i++){var car=small(id++,4);double z=end-half-i*(car.length()+deck5.gap());placements.add(new StowageEngine.Placement(car,lane,geometry.laneCenters().get(lane),z,i+1));}}
        check(placements.size()==34,"manual candidate count");validate(deck5,geometry,placements);checks++;
        var bad=new StowageEngine.Placement(v,0,0,35000,1);
        reject(()->new StowageEngine().plan(one,0,List.of(bad),List.of(),centerGeometry),"fixed collision");
        var openInput=List.of(small(41,1),small(42,4));
        var engine=new StowageEngine();
        var original=engine.plan(one,0,List.of(),openInput);
        var explicitOpen=engine.plan(one,0,List.of(),openInput,DeckGeometry.centered(one,List.of()));
        check(original.equals(explicitOpen),"OPEN engine compatibility");
        var limited=new CasingPlanner(LoadingGroupPolicy.DEFAULT,1,V63Tests.BUDGET)
                .initial(base,0,openInput,obs,PlacementStrategy.CAPACITY_FIRST,BalanceObjective.CENTER_OFFSET,false,null);
        check(limited.limitReached()&&limited.status().equals("BEST_SO_FAR"),"budget status");
        var planner=new CasingPlanner(LoadingGroupPolicy.DEFAULT,200,V63Tests.BUDGET);
        var oldPlacement=new StowageEngine.Placement(v,0,0,35000,1);
        var oldOpen=new CasingPlanner.LayoutPlan(plan(one,List.of(oldPlacement)),DeckGeometry.centered(one,List.of()));
        reject(()->planner.initial(one,0,List.of(v),obs,PlacementStrategy.CAPACITY_FIRST,
                BalanceObjective.CENTER_OFFSET,true,oldOpen),"incompatible open incumbent");
        var initial=planner.initial(base,0,openInput,obs,PlacementStrategy.CAPACITY_FIRST,BalanceObjective.CENTER_OFFSET,false,null);
        var remaining=initial.result().plan().result().placements().stream().filter(p->p.vehicle().exit()>1).toList();
        var arrival=V63Tests.vehicle(43,0,0,1,4);
        var after=planner.next(initial.result(),1,remaining,List.of(arrival),PlacementStrategy.CAPACITY_FIRST);
        new PlacementValidator().validate(after.plan(),1,remaining,List.of(arrival),after.geometry());checks++;
        var heavyDeck=new StowageEngine.Deck(base.width(),base.length(),base.height(),base.maneuver(),base.gap(),300,base.maxKg(),List.of(2495,2495));
        var heavyGeometry=DeckGeometry.centered(heavyDeck,obs);
        var early=V63Tests.vehicle(51,7,0,0,1);
        var later=V63Tests.vehicle(52,8,0,0,4);
        var heavyResult=engine.plan(heavyDeck,0,List.of(),List.of(early,later),heavyGeometry);
        check(heavyResult.placements().size()==2,"initial simultaneous heavy");
        var remainHeavy=heavyResult.placements().stream().filter(p->p.vehicle().exit()>1).toList();
        var incoming=V63Tests.vehicle(53,7,0,1,3);
        var nextHeavy=planner.next(new CasingPlanner.LayoutPlan(new DynamicPlanner.Plan(heavyDeck,heavyResult),heavyGeometry),
                1,remainHeavy,List.of(incoming),PlacementStrategy.CAPACITY_FIRST);
        new PlacementValidator().validate(nextHeavy.plan(),1,remainHeavy,List.of(incoming),heavyGeometry);
        check(nextHeavy.plan().result().placements().size()==2,"group limit restored with casing");
        var nextWeighted=planner.next(new CasingPlanner.LayoutPlan(new DynamicPlanner.Plan(heavyDeck,heavyResult),heavyGeometry),
                1,remainHeavy,List.of(incoming),PlacementStrategy.AUTO,BalanceObjective.MASS_WEIGHTED_MOMENT);
        new PlacementValidator().validate(nextWeighted.plan(),1,remainHeavy,List.of(incoming),heavyGeometry);checks++;
        try {
            planner.next(new CasingPlanner.LayoutPlan(plan(one,List.of(bad)),centerGeometry),0,List.of(bad),List.of(),PlacementStrategy.AUTO);
            throw new AssertionError("invalid fixed state accepted");
        } catch (IllegalArgumentException expected) {
            check(expected.getMessage().contains("INCOMPATIBLE_FIXED_LAYOUT"),"fixed failure reason");
        }
        System.out.println("PASS geometry checks="+checks+" manual_34=PASS path=STRAIGHT_LANE_ONLY");
    }
}
