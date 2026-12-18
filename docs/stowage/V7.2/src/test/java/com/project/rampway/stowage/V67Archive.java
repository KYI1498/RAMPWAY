package com.project.rampway.stowage;

import java.nio.file.*;
import java.util.*;
import java.util.stream.Collectors;

/** V6.6 산출물의 좌표와 입력 fixture를 읽어 현재 검증기에 넘길 후보를 복원한다. */
public final class V67Archive {
    record Key(String scenario,String profile,String cap,String layout,String wall,String phase,String strategy,String objective) {}
    private final Map<Key,Map<String,String>> rows=new LinkedHashMap<>();
    private final Map<Key,List<Map<String,String>>> placements;
    private final Map<Key,List<Map<String,String>>> lanes;
    private static List<Map<String,String>> read(Path p)throws Exception {
        var lines=Files.readAllLines(p);var header=V65Replay.parse(lines.getFirst());
        return lines.stream().skip(1).map(x->V65Replay.row(header,x)).toList();
    }
    static Key key(Map<String,String> r){return new Key(r.get("scenario"),r.get("profile"),r.get("cap_ratio"),r.get("layout_id"),r.get("wall_gap_mm"),r.get("phase"),r.get("strategy"),r.get("balance_objective"));}
    public V67Archive(Path dir)throws Exception {
        for(var r:read(dir.resolve("test-results.csv")))if(rows.put(key(r),r)!=null)throw new IllegalArgumentException("Duplicate prior key");
        placements=read(dir.resolve("placement-results.csv")).stream().collect(Collectors.groupingBy(V67Archive::key));
        lanes=read(dir.resolve("lane-results.csv")).stream().collect(Collectors.groupingBy(V67Archive::key));
    }
    Map<Key,Map<String,String>> rows(){return Collections.unmodifiableMap(rows);}
    static int profile(String name){return name.equals("LEGACY")?0:1;}
    static int length(String name){return name.equals("OPEN")?0:Integer.parseInt(name.substring("CASING_L".length()));}
    static List<StowageEngine.Vehicle> requested(String name,int profile){
        if(name.equals("MIXED15"))return V63Tests.mixed(profile);
        if(name.startsWith("DEMAND_")) {
            int[][] d={{10,12,3,1,1},{8,8,4,1,2,0,0,1},{4,4,2,2,2,0,0,1,0,1},{4,4,2,0,0,0,0,0,1},
                    {4,4,2,0,0,0,0,2},{4,4,2,0,0,0,0,1,1},{1,1,1,1,1,1,1,1,1,1,1,1,1,1,1}};
            return V63Tests.repeat(d[Integer.parseInt(name.substring(7))],profile,false);
        }
        String[] p=name.split("_");int type=switch(p[1]){case "SMALL"->0;case "MEDIUM"->1;case "LARGE"->2;default->throw new IllegalArgumentException(name);};
        int[] count=new int[15];count[type]=Integer.parseInt(p[2]);return V63Tests.repeat(count,profile,true);
    }
    List<StowageEngine.Vehicle> input(Key k) {
        var requested=requested(k.scenario(),profile(k.profile()));
        if(!k.phase().equals("FIXED_SET"))return requested;
        var open=new Key(k.scenario(),k.profile(),k.cap(),"OPEN",k.wall(),"ADMISSION","AUTO",k.objective());
        var baseline=rows.get(open);if(baseline==null)throw new IllegalArgumentException("Missing OPEN fixed baseline "+open);
        var accepted=new HashSet<Long>();if(!baseline.get("placed_ids").isBlank())for(String id:baseline.get("placed_ids").split("\\|"))accepted.add(Long.parseLong(id));
        return requested.stream().filter(v->accepted.contains(v.id())).toList();
    }
    RecoveryPlanner.Seed seed(Key k,List<StowageEngine.Vehicle> input) {
        var row=rows.get(k);if(row==null||!row.get("validation").equals("PASS"))return null;
        var laneRows=new ArrayList<>(lanes.getOrDefault(k,List.of()));laneRows.sort(Comparator.comparingInt(x->Integer.parseInt(x.get("lane"))));
        var widths=laneRows.stream().map(x->(int)Double.parseDouble(x.get("width_mm"))).toList();
        var centers=laneRows.stream().map(x->Double.parseDouble(x.get("x_mm"))).toList();
        var base=V66Fixtures.deck(Integer.parseInt(k.wall()),Double.parseDouble(k.cap()));
        var d=new StowageEngine.Deck(base.width(),base.length(),base.height(),base.maneuver(),base.gap(),base.wall(),base.maxKg(),widths);
        var geom=new DeckGeometry(centers,V66Fixtures.obstacles(d,length(k.layout())));
        var ps=new ArrayList<StowageEngine.Placement>();
        for(var x:placements.getOrDefault(k,List.of())) {
            long id=Long.parseLong(x.get("vehicle_id"));var v=input.stream().filter(a->a.id()==id).findFirst().orElseThrow();
            if(!v.type().name().equals(x.get("type"))||v.kg()!=Double.parseDouble(x.get("kg"))||v.length()!=Integer.parseInt(x.get("length_mm"))||v.width()!=Integer.parseInt(x.get("width_mm"))||v.height()!=Integer.parseInt(x.get("height_mm"))||v.board()!=Integer.parseInt(x.get("board"))||v.exit()!=Integer.parseInt(x.get("exit")))throw new IllegalArgumentException("Fixture differs for "+id);
            var order=x.get("loading_order");ps.add(new StowageEngine.Placement(v,Integer.parseInt(x.get("lane")),Double.parseDouble(x.get("x_mm")),Double.parseDouble(x.get("z_mm")),order.equals("null")?null:Integer.valueOf(order)));
        }
        var rejected=new ArrayList<StowageEngine.Rejection>();String rejects=row.get("rejected_ids_and_reasons");
        if(!rejects.isBlank())for(String entry:rejects.split("\\|")){var parts=entry.split(":",2);rejected.add(new StowageEngine.Rejection(Long.parseLong(parts[0]),parts[1]));}
        double weight=ps.stream().mapToDouble(p->p.vehicle().kg()).sum(),moment=ps.stream().mapToDouble(StowageEngine::moment).sum();
        var plan=new DynamicPlanner.Plan(d,new StowageEngine.Result(List.copyOf(ps),List.copyOf(rejected),weight,moment));
        new PlacementValidator().validate(plan,0,List.of(),input,geom);
        return new RecoveryPlanner.Seed(new CasingPlanner.LayoutPlan(plan,geom),input,LoadingGroupPolicy.DEFAULT);
    }
}
