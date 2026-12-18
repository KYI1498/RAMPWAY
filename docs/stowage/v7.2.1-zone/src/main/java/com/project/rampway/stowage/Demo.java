package com.project.rampway.stowage;

import java.util.*;

public class Demo {
    private static final PlacementValidator validator = new PlacementValidator();
    public static void main(String[] args) {
        var deck = new StowageEngine.Deck(12175,38670,4500,6000,600,300,175277,List.of(1835,1835,1835,1835,1835));
        var planner = new DynamicPlanner();
        var cars = new ArrayList<StowageEngine.Vehicle>();
        for (int i=1;i<=30;i++) cars.add(car(i,0,i<=5?1:4,1550));
        var first = planner.initial(deck,0,cars);
        validator.validate(first,0,List.of(),cars);
        check(first.result().placements().size()==30,"30 cars");
        var fixed = first.result().placements().stream().filter(p->p.vehicle().exit()>1).toList();
        var arrivals = List.of(car(31,1,3,1550));
        var next = planner.next(first,1,fixed,arrivals);
        validator.validate(next,1,fixed,arrivals);
        check(next.result().placements().size()==26,"Intermediate stop");
        check(next.deck().equals(first.deck()),"Lane pattern changed");
        System.out.println("PASS: 중형차 30대, 중간 기항지 26대, 기존 위치 유지");
        groupTests();
        var mixed = mixedVehicles();
        for (int ratio : new int[]{80,85,90,95,100}) {
            var capped = new StowageEngine.Deck(deck.width(),deck.length(),deck.height(),deck.maneuver(),deck.gap(),deck.wall(),deck.maxKg()*ratio/100,deck.widths());
            var plan = planner.initial(capped,0,mixed);
            validator.validate(plan,0,List.of(),mixed);
            print("중량 상한 비율 " + ratio + "%",plan);
            var m=BalanceEvaluator.evaluate(plan);
            System.out.printf("기항지 최대 횡모멘트=%.2f kg·m, 정규화 최대=%.4f, 종방향 중심 편차=%.3f m%n",m.worstMoment(),m.normalizedWorst(),m.longitudinalOffset());
            System.out.printf("최대 종방향 편차=%.3f m, 정규화=%.4f%n",m.worstLongitudinalOffset(),m.normalizedLongitudinal());
        }
        var heavy = List.of(car(999,0,4,180000));
        var rejected = planner.initial(deck,0,heavy);
        validator.validate(rejected,0,List.of(),heavy);
        check(rejected.result().placements().isEmpty() && rejected.result().rejected().getFirst().reason().equals("WEIGHT_LIMIT"),"Weight limit");
        System.out.println("PASS: 중량 제한 및 정적 배치 검증");
    }
    private static void groupTests() {
        var policy = LoadingGroupPolicy.DEFAULT;
        var deck = new StowageEngine.Deck(12175,38670,4500,6000,600,300,175277,List.of(2495,2495,2495));
        var engine = new StowageEngine();
        var a = testVehicle(201,VehicleType.TRUCK_18T,0,1);
        var b = testVehicle(202,VehicleType.TRUCK_25T,0,4);
        var c = testVehicle(203,VehicleType.DUMP,0,4);
        check(!policy.allows(List.of(a,b,c)),"Mixed heavy limit");
        var first = engine.plan(deck,0,List.of(),List.of(a,b));
        check(first.placements().size()==2,"Two heavy vehicles");
        var blocked = engine.plan(deck,0,first.placements(),List.of(c));
        check(blocked.rejected().getFirst().reason().equals("GROUP_LIMIT"),"Third heavy rejected");
        var remaining = first.placements().stream().filter(p->p.vehicle().exit()>1).toList();
        var arrival = testVehicle(204,VehicleType.DUMP,1,4);
        var next = engine.plan(deck,1,remaining,List.of(arrival));
        validator.validate(new DynamicPlanner.Plan(deck,next),1,remaining,List.of(arrival));
        check(next.placements().size()==2,"Capacity released after unloading");
        var mixers = java.util.stream.IntStream.range(0,5).mapToObj(i->testVehicle(300+i,VehicleType.MIXER,0,4)).toList();
        var tankers = java.util.stream.IntStream.range(0,4).mapToObj(i->testVehicle(400+i,VehicleType.TANKER_20KL,0,4)).toList();
        check(policy.allows(mixers.subList(0,4)) && !policy.allows(mixers),"Mixer limit");
        check(policy.allows(tankers.subList(0,3)) && !policy.allows(tankers),"Tanker limit");
        check(policy.allows(List.of(a,b,mixers.get(0))),"Independent mixer");
        check(!policy.allows(List.of(a,b,tankers.get(0))),"Heavy tanker limit");
        var medium = java.util.stream.IntStream.range(0,13).mapToObj(i->testVehicle(500+i,i%2==0?VehicleType.TRUCK_5T:VehicleType.TRACK,0,4)).toList();
        check(policy.allows(medium.subList(0,12)) && !policy.allows(medium),"Medium combined limit");
        System.out.println("PASS: 그룹 합산 제한, 믹서/탱크로리 예외, 하선 후 한도 복원");
    }
    private static StowageEngine.Vehicle testVehicle(long id,VehicleType type,int board,int exit) {
        return new StowageEngine.Vehicle(id,type,PriorityType.GENERAL,8000,2490,3000,20000,board,exit);
    }
    private static StowageEngine.Vehicle car(long id,int board,int exit,double kg) {
        return new StowageEngine.Vehicle(id,VehicleType.MEDIUM,PriorityType.GENERAL,4845,1835,1455,kg,board,exit);
    }
    private static List<StowageEngine.Vehicle> mixedVehicles() {
        int[][] specs={{3595,1595,1460,1300},{4845,1835,1455,1550},{5460,1900,1495,2000},{8660,2420,2660,10930},{5135,1740,1970,2805},{4855,2310,2915,6520},{11395,2500,3780,16748},{12610,2490,2870,32870},{12630,2495,2980,42500},{8315,2490,3835,20000},{13815,2495,3950,25000},{8990,2490,3200,18000},{11110,3340,4300,20000},{16700,2490,3455,25000},{9835,2490,3195,25865}};
        var vehicles = new ArrayList<StowageEngine.Vehicle>();
        for(int i=0;i<specs.length;i++) {
            var s=specs[i];
            vehicles.add(new StowageEngine.Vehicle(i+100,VehicleType.values()[i],i==3?PriorityType.WHITELIST:PriorityType.GENERAL,s[0],s[1],s[2],s[3],0,1+i%4));
        }
        return vehicles;
    }
    private static void print(String title,DynamicPlanner.Plan plan) {
        var r=plan.result(); var ps=r.placements();
        double heavyKg=0, weightedDistance=0, left=0,right=0,center=0, distance=0; int count=0;
        for(var p:ps) {
            double kg=p.vehicle().kg();
            if(p.x()<0) left+=kg; else if(p.x()>0) right+=kg; else center+=kg;
            if(p.vehicle().type().prefersCenter()) { heavyKg+=kg; weightedDistance+=kg*Math.abs(p.x())/1000; distance+=Math.abs(p.x())/1000; count++; }
        }
        System.out.printf("%n%s: 차선=%s, 적재=%d, 미배치=%d, 중량=%.0f kg%n",title,plan.deck().widths(),ps.size(),r.rejected().size(),r.kg());
        System.out.printf("횡모멘트=%.2f kg·m, 화물·특수차 평균거리=%.3f m, 중량가중거리=%.3f m%n",r.momentKgM(),count==0?0:distance/count,heavyKg==0?0:weightedDistance/heavyKg);
        System.out.printf("좌/중앙/우 중량=%.0f / %.0f / %.0f kg%n",left,center,right);
        for(var p:ps) System.out.printf("%d %s %s exit=%d lane=%d x=%.1f z=%.1f order=%d%n",p.vehicle().id(),p.vehicle().type(),p.vehicle().priority(),p.vehicle().exit(),p.lane(),p.x(),p.z(),p.loadingOrder());
        System.out.println(r.rejected());
    }
    private static void check(boolean condition,String message) { if(!condition) throw new AssertionError(message); }
}
