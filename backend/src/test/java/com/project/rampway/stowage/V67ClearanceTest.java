package com.project.rampway.stowage;

import java.util.List;
import java.util.ArrayList;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/** 필수 구조물 간격 및 이전 후보 재검증 검사. */
public final class V67ClearanceTest {
    private static int checks;
    private static final List<String> cases=new ArrayList<>();
    private static void evidence(String name,long id,String relation,double actual,double required,boolean accepted) {
        cases.add(String.format(Locale.ROOT,"\"SYNTHETIC/%s\",%d,%s,%.6f,%.3f,%s,\"boundary unit test\"",name,id,relation,actual,required,accepted?"PASS":"REJECTED_AS_REQUIRED"));
    }
    private static void check(boolean value,String name){checks++;if(!value)throw new AssertionError(name);}
    private static void reject(Runnable action,String name){
        try{action.run();throw new AssertionError("accepted "+name);}catch(IllegalArgumentException|IllegalStateException expected){checks++;}
    }
    private static StowageEngine.Deck deck(){return new StowageEngine.Deck(12175,38670,4500,6000,600,300,175277,List.of(1595));}
    private static DynamicPlanner.Plan plan(StowageEngine.Deck d,StowageEngine.Placement p){
        return new DynamicPlanner.Plan(d,new StowageEngine.Result(List.of(p),List.of(),p.vehicle().kg(),StowageEngine.moment(p)));
    }
    public static void main(String[] args){
        var d=deck();var obstacle=V66Fixtures.obstacles(d,5000).getFirst();var p=obstacle.physical();
        for(double bad:new double[]{300,599,-1,Double.NaN}){
            reject(()->new DeckObstacle("BAD",DeckObstacle.Type.CASING,p,new DeckObstacle.Clearance(bad,600,1000)),"side="+bad);
            if(bad==300 || bad==599)evidence("CONFIG_SIDE_"+(int)bad,0,"CASING_SIDE_CONFIG",bad,600,false);
        }
        reject(()->new DeckObstacle("BAD",DeckObstacle.Type.CASING,p,new DeckObstacle.Clearance(600,599,1000)),"rear 599");
        evidence("CONFIG_REAR_599",0,"CASING_REAR_CONFIG",599,600,false);
        reject(()->new DeckObstacle("BAD",DeckObstacle.Type.CASING,p,new DeckObstacle.Clearance(600,600,999)),"entrance 999");
        evidence("CONFIG_ENTRY_999",0,"STAIR_ENTRANCE_CONFIG",999,1000,false);
        new DeckObstacle("BULK",DeckObstacle.Type.BULKHEAD,p,new DeckObstacle.Clearance(600,600,600));checks++;
        reject(()->new DeckObstacle("BULK",DeckObstacle.Type.BULKHEAD,p,new DeckObstacle.Clearance(599,600,600)),"bulkhead 599");
        for(int wall:new int[]{300,600})for(int sign:new int[]{-1,1})for(int gap:new int[]{600,599,300}){
            var deck=new StowageEngine.Deck(12175,38670,4500,6000,600,wall,175277,List.of(1595));
            var v=V63Tests.vehicle(10,0,0,0,4);double x=sign*(800+gap+v.width()/2.0);
            var placement=new StowageEngine.Placement(v,0,x,35000,1);var geom=new DeckGeometry(List.of(x),List.of(obstacle));
            Runnable validate=()->new PlacementValidator().validate(plan(deck,placement),0,List.of(),List.of(v),geom);
            if(gap==600){validate.run();checks++;}else reject(validate,"side "+sign+" gap "+gap+" wall "+wall);
            evidence("SIDE_"+sign+"_WALL_"+wall+"_"+gap,v.id(),"CASING_SIDE",gap,600,gap==600);
        }
        var vehicle=V63Tests.vehicle(11,0,0,0,4);double half=vehicle.length()/2.0;
        var centerGeometry=DeckGeometry.centered(d,List.of(obstacle));
        for(int gap:new int[]{1000,999,600}) {
            var placement=new StowageEngine.Placement(vehicle,0,0,p.minZ()-gap-half,1);
            Runnable validate=()->new PlacementValidator().validate(plan(d,placement),0,List.of(),List.of(vehicle),centerGeometry);
            if(gap==1000){validate.run();checks++;}else reject(validate,"entrance "+gap);
            evidence("ENTRANCE_"+gap,vehicle.id(),"STAIR_ENTRANCE",gap,1000,gap==1000);
        }
        var interior=new DeckObstacle("REAR",DeckObstacle.Type.CASING,new DeckObstacle.Rectangle(-800,800,15000,18000),new DeckObstacle.Clearance(600,600,1000));
        for(int gap:new int[]{600,599}){
            var placement=new StowageEngine.Placement(vehicle,0,0,interior.physical().maxZ()+gap+half,1);
            boolean overlaps=PlacementValidator.overlapsNoParking(placement,interior.noParking(d));
            check(overlaps==(gap<600),"rear boundary "+gap);
            evidence("REAR_"+gap,vehicle.id(),"CASING_REAR",gap,600,gap==600);
        }
        var bulkhead=new DeckObstacle("BULK",DeckObstacle.Type.BULKHEAD,new DeckObstacle.Rectangle(-800,800,15000,18000),new DeckObstacle.Clearance(600,600,600));
        for(int gap:new int[]{600,599}){
            double x=800+gap+vehicle.width()/2.0;var placement=new StowageEngine.Placement(vehicle,0,x,16500,1);
            boolean overlaps=PlacementValidator.overlapsNoParking(placement,bulkhead.noParking(d));check(overlaps==(gap<600),"bulkhead boundary");
            evidence("BULKHEAD_"+gap,vehicle.id(),"BULKHEAD",gap,600,gap==600);
        }
        for(int wall:new int[]{300,600})for(int gap:new int[]{wall,wall-1}){
            var dWall=new StowageEngine.Deck(12175,38670,4500,6000,600,wall,175277,List.of(1595));
            double x=-dWall.width()/2.0+gap+vehicle.width()/2.0;var placement=new StowageEngine.Placement(vehicle,0,x,10000,1);var geom=new DeckGeometry(List.of(x),List.of());
            Runnable validate=()->new PlacementValidator().validate(plan(dWall,placement),0,List.of(),List.of(vehicle),geom);
            if(gap==wall){validate.run();checks++;}else reject(validate,"wall boundary");
            evidence("WALL_"+wall+"_"+gap,vehicle.id(),"DECK_WALL",gap,wall,gap==wall);
        }
        var v1=V63Tests.vehicle(31,0,0,0,4);var v2=V63Tests.vehicle(32,0,0,0,4);
        for(int gap:new int[]{600,599}){
            var a=new StowageEngine.Placement(v1,0,0,15000,1);var b=new StowageEngine.Placement(v2,0,0,15000+v1.length()+gap,2);
            double kg=v1.kg()+v2.kg();var candidate=new DynamicPlanner.Plan(d,new StowageEngine.Result(List.of(a,b),List.of(),kg,0));
            Runnable validate=()->new PlacementValidator().validate(candidate,0,List.of(),List.of(v1,v2),DeckGeometry.centered(d,List.of()));
            if(gap==600){validate.run();checks++;}else reject(validate,"vehicle gap");
            evidence("VEHICLE_"+gap,v1.id(),"VEHICLE_GAP",gap,600,gap==600);
        }
        var invalidGap=new StowageEngine.Deck(12175,38670,4500,6000,599,300,175277,List.of(1595));
        reject(()->DeckGeometry.centered(invalidGap,List.of(obstacle)).validateFor(invalidGap),"vehicle gap 599");
        reject(()->new RecoveryPlanner(LoadingGroupPolicy.DEFAULT,175277).begin(invalidGap,0,List.of(),List.of(obstacle),PlacementStrategy.AUTO,BalanceObjective.CENTER_OFFSET,false,null),"recovery gap");
        var v=V63Tests.vehicle(20,0,0,0,4);var oldPlacement=new StowageEngine.Placement(v,0,0,35000,1);
        var oldPlan=plan(d,oldPlacement);var old=new CasingPlanner.LayoutPlan(oldPlan,DeckGeometry.centered(d,List.of()));
        var seed=new RecoveryPlanner.Seed(old,List.of(v),LoadingGroupPolicy.DEFAULT);
        for(var strategy:PlacementStrategy.values()) {
            var session=new RecoveryPlanner(LoadingGroupPolicy.DEFAULT,175277).begin(d,0,List.of(v),List.of(obstacle),strategy,BalanceObjective.CENTER_OFFSET,true,seed);
            var result=session.advance(10);check(result.seedStatus().equals("REJECTED_CONSTRAINT"),"old OPEN seed collision");
            check(result.best()!=null,"repair found position");
            new PlacementValidator().validate(result.best().plan(),0,List.of(),List.of(v),result.best().geometry());checks++;
            var locked=session.lockSelected().advance(20);
            check(locked.best()!=null&&locked.best().plan().result().placements().size()==1,"fixed set protected");
        }
        var changed=new StowageEngine.Vehicle(v.id(),v.type(),v.priority(),v.length(),v.width(),v.height(),v.kg()+1,v.board(),v.exit());
        reject(()->new RecoveryPlanner(LoadingGroupPolicy.DEFAULT,175277).begin(d,0,List.of(changed),List.of(),PlacementStrategy.AUTO,BalanceObjective.CENTER_OFFSET,true,seed),"changed input seed");
        var zone=obstacle.noParking(d);check(zone.minX()==-1400&&zone.maxX()==1400&&Math.abs(zone.areaSquareMetres()-17.64)<1e-9,"no parking dimensions");
        if(args.length>0){
            try {
                var output=new ArrayList<String>();output.add("case_key,vehicle_id,relation,actual_mm,required_mm,status,note");output.addAll(cases);
                Files.write(Path.of(args[0]),output);
                if(args.length>1){
                    var existing=Files.readAllLines(Path.of(args[1]));
                    existing.removeIf(line->line.startsWith("\"SYNTHETIC/"));
                    String suffix=existing.getFirst().contains("clearance_policy_id")?",DIR_600_600_1000,N/A":"";
                    for(String item:cases)existing.add(item+suffix);
                    Files.write(Path.of(args[1]),existing);
                }
            } catch(java.io.IOException ex){throw new IllegalStateException(ex);}
        }
        System.out.println("PASS mandatory-clearance assertions="+checks+" recorded_boundaries="+cases.size());
    }
}
