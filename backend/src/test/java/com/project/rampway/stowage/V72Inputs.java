package com.project.rampway.stowage;

import java.util.*;
import java.io.*;
import java.nio.file.*;
import static com.project.rampway.stowage.ReservationWitness.*;
import static com.project.rampway.stowage.MultiStopPlanner.*;
import com.project.rampway.stowage.StowageEngine.Vehicle;
import com.project.rampway.stowage.StowageEngine.Placement;

/** Build a portable, human-readable lock. verify mode never calls the search engine. */
public final class V72Inputs {
    static List<Long> numbers(String s) {
        if(s.equals("[]")) return List.of();
        return Arrays.stream(s.substring(1,s.length()-1).split(", ")).map(Long::valueOf).toList();
    }
    static void emit(PrintWriter out,Object... a) {
        out.println(Arrays.stream(a).map(String::valueOf).collect(java.util.stream.Collectors.joining("\t")));
    }
    static final String SHA="db69ac8b884255c5b168cf4fd2cc3e350cee74687d0bde762c5f5494d4df0531";
    record Input(Fixture f,Proof witness,String split) {}
    static List<Input> read(Path dir)throws Exception {
        var raw=Files.readAllBytes(dir.resolve("normal-lock.tsv"));
        check(HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(raw)).equals(SHA),"LOCK_SHA256");
        var result=new ArrayList<Input>();
        var split=new HashMap<String,String>();
        var manifest=Files.readAllLines(dir.resolve("scenario-manifest.csv"));
        var expected=new HashSet<String>();
        for(String line:manifest) if(line.contains(",\"NORMAL\",")) {
            var f=line.replace("\"","").split(",");
            split.put(f[4],f[6]);check(expected.add(f[4]+"/"+f[16]),"DUPLICATE_CERTIFICATE");
        }
        int count=0,events=0,cars=0,fixed=0;
        String[] head=null;
        var ports=new ArrayList<String>();
        var requests=new LinkedHashMap<Long,Vehicle>();
        var visits=new ArrayList<Visit>();
        var ps=new ArrayList<Placement>();
        List<Long> off=null,on=null;
        Layout layout=null;
        for(String line:Files.readAllLines(dir.resolve("normal-lock.tsv"))) {
            var a=line.split("\t");
            switch(a[0]) {
                case "FIXTURE" -> {check(head==null,"NESTED");head=a;ports.clear();requests.clear();visits.clear();}
                case "PORT" -> {check(ports.size()==Integer.parseInt(a[1]),"ORDER");ports.add(a[2]);}
                case "REQUEST" -> {
                    var v=new Vehicle(Long.parseLong(a[1]),VehicleType.valueOf(a[2]),PriorityType.valueOf(a[3]),
                        Integer.parseInt(a[4]),Integer.parseInt(a[5]),Integer.parseInt(a[6]),Double.parseDouble(a[7]),
                        Integer.parseInt(a[8]),Integer.parseInt(a[9]));
                    check(requests.put(v.id(),v)==null,"DUPLICATE");
                }
                case "EVENT" -> {
                    check(layout==null,"ORDER");ps.clear();off=numbers(a[1]);on=numbers(a[2]);
                    layout=new Layout(numbers(a[3]).stream().map(Math::toIntExact).toList(),
                        Arrays.stream(a[4].substring(1,a[4].length()-1).split(", ")).map(Double::valueOf).toList());
                }
                case "CAR" -> {
                    check(layout!=null,"POSITION");
                    ps.add(new Placement(requests.get(Long.parseLong(a[1])),Integer.parseInt(a[2]),Double.parseDouble(a[3]),
                        Double.parseDouble(a[4]),a[5].equals("null")?null:Integer.valueOf(a[5])));
                }
                case "END_EVENT" -> {visits.add(new Visit(off,on,new State(layout,ps)));layout=null;events++;}
                case "END_FIXTURE" -> {
                    var route=new ArrayList<Stop>();
                    for(int j=0;j<ports.size();j++) {
                        final int i=j;
                        route.add(new Stop(i,ports.get(i),requests.values().stream().filter(v->v.board()==i).toList()));
                    }
                    var f=new Fixture(head[1],Long.parseLong(head[2]),head[3],head[4],route,State.empty());
                    var proof=new Proof(head[5],visits);
                    check(f.requests().size()==requests.size() && proof.fingerprint().equals(head[6])
                        && expected.remove(head[5]+"/"+head[6]),"PROOF_HASH");
                    var m=replay(f,proof);
                    result.add(new Input(f,proof,split.get(head[5])));fixed+=m.fixed();cars+=requests.size();count++;head=null;
                }
                default -> throw new IllegalArgumentException("FORMAT");
            }
        }
        check(head==null && layout==null && count>0 && expected.isEmpty(),"TRUNCATED");
        System.out.println("PASS LOCK fixtures="+count+" visits="+events+" reservations="+cars+" fixed="+fixed);
        check(count==62 && cars==1954,"LOCK_COUNTS");
        result.sort(Comparator.comparing(x->x.split.equals("HOLDOUT")));
        return List.copyOf(result);
    }

    record Base(String mode,String strategy,List<State> states,int evaluated,double seed,double search,double validation,double wall,String source) {}
    static void save(Path file,Fixture f,List<Base> cases)throws Exception {
        try(var out=new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(file)))) {
            out.writeUTF(f.fingerprint());
            for(var b:cases) {
                out.writeUTF(b.mode);out.writeUTF(b.strategy);out.writeInt(b.evaluated);
                out.writeDouble(b.seed);out.writeDouble(b.search);out.writeDouble(b.validation);out.writeDouble(b.wall);
                out.writeUTF(b.source);
                for(var s:b.states) {
                    out.writeInt(s.layout().widths().size());
                    for(var w:s.layout().widths())out.writeInt(w);
                    for(var x:s.layout().centers())out.writeDouble(x);
                    out.writeInt(s.cars().size());
                    for(var p:s.cars()){
                        out.writeLong(p.vehicle().id());out.writeInt(p.lane());out.writeDouble(p.x());out.writeDouble(p.z());
                        out.writeInt(p.loadingOrder()==null?-1:p.loadingOrder());
                    }
                }
            }
        }
    }
    static List<Base> load(Path file,Fixture f)throws Exception {
        var r=new ArrayList<Base>();
        var cars=new HashMap<Long,Vehicle>();for(var v:f.requests()) cars.put(v.id(),v);
        try(var in=new DataInputStream(new BufferedInputStream(Files.newInputStream(file)))) {
            check(in.readUTF().equals(f.fingerprint()),"BASE_HASH");
            for(int n=0;n<4;n++) {
                String mode=in.readUTF(),strategy=in.readUTF();int evaluated=in.readInt();
                double seed=in.readDouble(),search=in.readDouble(),validation=in.readDouble(),wall=in.readDouble();
                String source=in.readUTF();var states=new ArrayList<State>();
                for(var stop:f.visits()) {
                    int size=in.readInt();var widths=new ArrayList<Integer>();var centers=new ArrayList<Double>();
                    for(int j=0;j<size;j++)widths.add(in.readInt());
                    for(int j=0;j<size;j++)centers.add(in.readDouble());
                    var ps=new ArrayList<Placement>();
                    for(int j=in.readInt();j>0;j--) {
                        var v=cars.get(in.readLong());int l=in.readInt();double x=in.readDouble(),z=in.readDouble();int o=in.readInt();
                        ps.add(new Placement(v,l,x,z,o<0?null:o));
                    }
                    states.add(new State(new Layout(widths,centers),ps));
                }
                replay(f,capture(f,states));
                r.add(new Base(mode,strategy,List.copyOf(states),evaluated,seed,search,validation,wall,source));
            }
        }
        return r;
    }
    public static void main(String[] args)throws Exception {
        var inputs=read(Path.of(args[0]));var out=Path.of(args[1]);Files.createDirectories(out);
        int n=0;
        for(var x:inputs) {
            var f=x.f;var list=new ArrayList<Base>();
            var blind=new ArrayList<V711Comparison.Trial>();
            for(var mode:List.of("BLIND","WARM")) for(int j=0;j<2;j++){
                long t=System.nanoTime();
                var trial=mode.equals("WARM")?V711Comparison.warm(f,x.witness,blind.get(j)):
                    j==0?V711Comparison.search(f,Strategy.FULL_VOYAGE,List.of(),0):
                    V711Comparison.search(f,null,List.of(V711Comparison.path(f,blind.getFirst().states())),
                        blind.getFirst().searchMs()+blind.getFirst().validationMs());
                double ms=V711Comparison.elapsed(t);
                check(trial.success(),"BASE_HOLD "+f.name());
                if(mode.equals("BLIND"))blind.add(trial);
                list.add(new Base(mode,trial.strategy(),trial.states(),trial.evaluations(),trial.seedMs(),
                    trial.searchMs(),trial.validationMs(),ms,trial.source()));
            }
            save(out.resolve(f.fingerprint()+".bin"),f,list);
            System.out.println("PASS baseline "+(++n)+" "+f.name()+" "+f.seed()+" "+f.profile()+" "+blind.getLast().metrics().peakEw());
        }
    }
}
