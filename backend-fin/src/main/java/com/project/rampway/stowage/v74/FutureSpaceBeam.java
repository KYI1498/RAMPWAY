package com.project.rampway.stowage.v74;

import java.util.*;
import static com.project.rampway.stowage.v74.MultiStopPlanner.*;
import com.project.rampway.stowage.v74.StowageEngine.Vehicle;
import com.project.rampway.stowage.v74.StowageEngine.Placement;
import com.project.rampway.stowage.v74.StowageEngine.Rejection;

/** Rolling search. All branches, including the incumbent, start AFTER confirmed discharge.
 * A prediction is never an event. Only Decision.proposal may be passed to confirm. */
public final class FutureSpaceBeam {
    public record Slot(int lane,double x,int width,double start,double end,List<Long> blockers,
                       boolean orderOK,boolean fits) {}
    public static Slot slot(State state,Vehicle v,int lane) {
        var l=state.layout();
        double x=l.centers().get(lane);
        int w=l.widths().get(lane);
        var g=l.geometry();
        double end=g.heightRestrictedEnd(x,v,g.accessibleEnd(l.deck(),x,v.width()));
        var blockers=new ArrayList<Long>();
        boolean order=true;
        for(var p:state.cars()) if(p.lane()==lane && p.vehicle().exit()>v.board()) {
            end=Math.min(end,p.z()-p.vehicle().length()/2.0-600);
            blockers.add(p.vehicle().id());
            if(p.vehicle().exit()<v.exit()) order=false;
        }
        return new Slot(lane,x,w,6600,end,List.copyOf(blockers),order,
                w>=v.width() && v.height()<=HeightZoneProfile.JOB.openMaxHeightMm && end>=6600+v.length() && order);
    }
    public record Revision(String version,List<Stop> visits) {
        public Revision { visits=List.copyOf(visits); Objects.requireNonNull(version); }
        public Revision tail() { return new Revision(version,visits.subList(1,visits.size())); }
    }
    public record Path(Revision revision,State start,List<State> steps) {
        public Path { steps=List.copyOf(steps); }
        public Path tail(State afterDischarge) {
            if(steps.size()<2 || !discharged(steps.getFirst(),revision.visits.get(1)).equals(afterDischarge))
                throw new IllegalArgumentException("Event mismatch");
            return new Path(revision.tail(),afterDischarge,steps.subList(1,steps.size()));
        }
    }
    public record Decision(Proposal proposal,Path prediction,Stats stats) {}
    public record Stats(int evaluated,int calls,int duplicates,int retained,int pruned,int validated,
                        long generationNs,long validationNs,long totalNs,String source,boolean limited) {}
    public record Node(int id,int parent,int root,List<State> steps,List<Long> missing,int firstFailure,
                       int rootMiss,double peak,double sum,double mx,double mz,double center,int risk,String source) {
        State last(){return steps.getLast();}
    }
    public interface Audit {
        default void layer(int depth,List<Node> nodes,List<Node> kept,int duplicate,int calls) {}
        default void rejected(int depth,int parent,int candidate,State fixed,State packed,Vehicle v,String reason) {}
    }
    private record Key(Revision revision,int visit,State loaded,List<Long> missed) {}
    private static final Comparator<Node> QUALITY=Comparator.comparingInt(Node::rootMiss)
        .thenComparingInt(n->n.missing.size());
    private static final Comparator<Node> BALANCE=Comparator.comparingDouble(Node::peak)
        .thenComparingDouble(Node::sum).thenComparingDouble(Node::mx).thenComparingDouble(Node::mz)
        .thenComparingDouble(Node::center);
    private static final Comparator<Node> FINAL=QUALITY.thenComparing(BALANCE).thenComparingInt(Node::risk);
    private static final Comparator<Node> PARTIAL=QUALITY.thenComparingInt(Node::risk).thenComparing(BALANCE);
    private int seq,eval,calls,duplicates,retained,pruned,validated;
    private long generation,validation;
    private boolean limited;
    private final Revision rev;
    private final int width,budget;
    private final Audit audit;
    private FutureSpaceBeam(Revision rev,int width,int budget,Audit audit) {
        this.rev=rev; this.width=width; this.budget=budget; this.audit=audit;
    }
    public static State discharged(State s,Stop stop) {
        return unload(s,stop.order(),s.cars().stream().filter(p->p.vehicle().exit()==stop.order())
            .map(p->p.vehicle().id()).toList());
    }
    public static Decision search(State start,Revision rev,int k,int budget,List<Path> seeds,Audit audit) {
        if(k<=0 || rev.visits.isEmpty() || budget<rev.visits.size()) throw new IllegalArgumentException("Budget");
        return new FutureSpaceBeam(rev,k,budget,audit).run(start,seeds);
    }
    private static Node origin(State s) {
        return new Node(0,-1,0,List.of(s),List.of(),-1,0,0,0,0,0,0,0,"START");
    }
    // Slot count is only a ranking hint. Competing requests are placed together by the next layer.
    private int risk(State s,int depth) {
        int risk=0;
        for(int j=depth+1;j<rev.visits.size();j++) {
            var needs=new HashMap<String,Integer>();
            for(var v:rev.visits.get(j).requests()) if(v.height()>HeightZoneProfile.JOB.coveredMaxHeightMm || v.width()>=2300) {
                String key=v.width()+"/"+v.length()+"/"+v.exit();
                int count=needs.merge(key,1,Integer::sum);
                int capacity=0;
                for(int i=0;i<s.layout().widths().size();i++) {
                    Slot a=slot(s,v,i);
                    if(a.fits) capacity+=(int)((a.end-a.start+600)/(v.length()+600));
                }
                if(capacity<count) risk++;
            }
        }
        return risk;
    }
    private Node extend(Node parent,State left,State s,int depth,String source) {
        long clock=System.nanoTime();
        var stop=rev.visits.get(depth);
        var ids=s.ids();
        var added=stop.requests().stream().filter(v->ids.contains(v.id())).toList();
        FixedPlacementValidator.transition(left,s,Set.of(),added);
        FixedPlacementValidator.validate(s,stop.order());
        validated++;
        validation+=System.nanoTime()-clock;
        var missing=new ArrayList<>(parent.missing);
        for(var v:stop.requests()) if(!ids.contains(v.id())) missing.add(v.id());
        var list=depth==0?new ArrayList<State>():new ArrayList<>(parent.steps);
        list.add(s);
        var b=s.balance(stop.order());
        int id=++seq;
        return new Node(id,parent.id,depth==0?id:parent.root,List.copyOf(list),List.copyOf(missing),
            parent.firstFailure>=0?parent.firstFailure:missing.isEmpty()?-1:stop.order(),
            depth==0?missing.size():parent.rootMiss,Math.max(parent.peak,b.weightedScore()),
            parent.sum+b.weightedScore(),Math.max(parent.mx,Math.abs(b.mxKgM())),
            Math.max(parent.mz,Math.abs(b.mzKgM())),Math.max(parent.center,b.centerScore()),risk(s,depth),source);
    }

    private List<Layout> layouts(State left,int depth) {
        var out=new LinkedHashSet<Layout>();
        var sizes=new TreeSet<Integer>();
        for(var stop:rev.visits.subList(depth,rev.visits.size())) for(var v:stop.requests())
            if(v.width()<=11600) sizes.add(v.width());
        out.add(left.layout());
        if(left.cars().isEmpty()) {
            for(int a:sizes) for(int b:sizes) for(int n=1;n<=5;n++) for(int split=1;split<=n;split++) {
                int spare=11600-600*(n-1)-a*split-b*(n-split);
                if(spare<0) continue;
                var widths=new ArrayList<>(Collections.nCopies(n,b));
                Collections.fill(widths.subList(0,split),a);
                for(int j=0;j<n;j++) {
                    var deck=V681Layout.deck(1,widths);
                    for(double offset:new double[]{0,-spare/2d,spare/2d}) {
                        var x=new ArrayList<Double>();
                        for(int i=0;i<n;i++) x.add(deck.x(i)+offset);
                        out.add(new Layout(widths,x));
                    }
                    Collections.rotate(widths,1);
                }
            }
        } else {
            var w=left.layout().widths(); var x=left.layout().centers();
            var occupied=new BitSet();
            for(var p:left.cars()) occupied.set(p.lane());
            for(int i=0;i<=w.size();i++) if(!occupied.get(i)) {
                double lo=i==0?-5800:x.get(i-1)+w.get(i-1)/2d+600;
                double hi=i+1>=w.size()?5800:x.get(i+1)-w.get(i+1)/2d-600;
                for(int size:sizes) if(hi-lo>=size) {
                    var widths=new ArrayList<>(w); var centers=new ArrayList<>(x);
                    if(i==w.size()){widths.add(size);centers.add(0d);}
                    widths.set(i,size);centers.set(i,(lo+hi)/2);
                    out.add(new Layout(widths,centers));
                }
            }
        }
        var list=new ArrayList<>(out);
        Collections.shuffle(list,new Random(681+depth));
        list.sort(Comparator.comparingInt((Layout l)->Math.abs(l.widths().size()-4)));
        return list;
    }

    // Optional translation of a NEW batch towards the ramp. Spacing within
    // the batch is preserved. Never translate any placement from the snapshot.
    private static State translate(State s,int order,boolean boundary) {
        double start=Double.POSITIVE_INFINITY,kg=0,moment=0;
        for(var p:s.cars()) {
            moment+=p.vehicle().kg()*(p.z()-28100);
            if(p.vehicle().board()==order) {
                kg+=p.vehicle().kg();
                start=Math.min(start,p.z()-p.vehicle().length()/2d);
            }
        }
        if(kg==0 || start<=6600) return s;
        double shift=Math.floor(Math.min(start-6600,boundary?start-6600:moment/kg));
        if(shift<=0) return s;
        return new State(s.layout(),s.cars().stream().map(p->p.vehicle().board()!=order?p:
                new Placement(p.vehicle(),p.lane(),p.x(),p.z()-shift,p.loadingOrder())).toList());
    }

    private List<Node> select(List<Node> nodes,boolean last) {
        nodes.sort(last?FINAL:PARTIAL);
        if(last || nodes.size()<=width) return List.copyOf(nodes.subList(0,Math.min(width,nodes.size())));
        var chosen=new ArrayList<Node>();
        var bucket=new HashSet<String>();
        // Diversify only within equal admission ranks. Always keep the best-scoring state.
        for(int i=0;i<nodes.size() && chosen.size()<width;) {
            int end=i+1;
            while(end<nodes.size() && QUALITY.compare(nodes.get(i),nodes.get(end))==0) end++;
            var deferred=new ArrayList<Node>();
            for(var n:nodes.subList(i,end)) {
                var s=n.last();
                var exits=new TreeMap<Integer,Integer>();
                for(var p:s.cars()) exits.merge(p.lane(),p.vehicle().exit(),Math::min);
                if(bucket.add(s.layout().widths()+"/"+exits)) chosen.add(n); else deferred.add(n);
                if(chosen.size()==width) break;
            }
            chosen.addAll(deferred.subList(0,Math.min(deferred.size(),width-chosen.size())));
            i=end;
        }
        return List.copyOf(chosen);
    }

    private Decision run(State start,List<Path> seeds) {
        long begin=System.nanoTime();
        int count=rev.visits.size(),first=rev.visits.getFirst().order();
        FixedPlacementValidator.validate(start,first);
        var ids=new HashSet<>(start.ids());
        for(var p:start.cars()) if(p.vehicle().exit()>=first+count || p.vehicle().board()>=first) throw new IllegalArgumentException("Exit");
        for(int i=0;i<count;i++) {
            var stop=rev.visits.get(i);
            if(stop.order()!=first+i) throw new IllegalArgumentException("Visit");
            for(var v:stop.requests()) if(!ids.add(v.id()) || v.exit()>=first+count)
                throw new IllegalArgumentException("ID/OD");
        }
        Node best=null;
        var active=new ArrayList<Path>();
        for(var seed:seeds) {
            if(!rev.equals(seed.revision) || !start.equals(seed.start) || seed.steps.size()!=count) continue;
            Node n=origin(start);
            for(int i=0;i<count;i++) {
                var left=i==0?start:discharged(n.last(),rev.visits.get(i));
                n=extend(n,left,seed.steps.get(i),i,"SEED"+active.size());
            }
            active.add(seed);
            if(best==null || FINAL.compare(n,best)<0) best=n;
        }
        List<Node> beam=List.of(origin(start));
        for(int depth=0;depth<count;depth++) {
            var stop=rev.visits.get(depth);
            int before=duplicates,oldCalls=calls;
            int allowance=(budget-eval)/(count-depth);
            var map=new LinkedHashMap<Key,Node>();
            int index=0;
            for(var parent:beam) {
                int share=allowance/beam.size()+(index++<allowance%beam.size()?1:0);
                if(share==0){limited=true;continue;}
                State left=depth==0?start:discharged(parent.last(),stop);
                long tic=System.nanoTime();
                var ls=stop.requests().isEmpty()?List.of(left.layout()):layouts(left,depth);
                generation+=System.nanoTime()-tic;
                if(depth==0) for(var seed:active) {
                    var n=extend(parent,left,seed.steps.getFirst(),0,"ROOT_SEED");
                    insert(map,n,stop);
                }
                int available=stop.requests().isEmpty()?1:ls.size()*12;
                if(available>share) limited=true;
                for(int j=0;j<Math.min(share,available);j++) {
                    tic=System.nanoTime();
                    var layout=ls.get(j%ls.size());
                    int variant=(j/ls.size()+j%ls.size())%12;
                    var engine=new StowageEngine(variant%2==0?0.5:0,variant%3==1,variant>=8?0.12:0)
                            .withOrdering(variant%4);
                    if(variant==5 || variant==10) {
                        int widest=stop.requests().stream().mapToInt(Vehicle::width).max().orElse(0);
                        var required=new HashSet<Long>();
                        for(var v:stop.requests()) if(v.width()==widest) required.add(v.id());
                        engine=engine.withRequired(required);
                    }
                    var result=engine.plan(layout.deck(),stop.order(),left.cars(),stop.requests(),layout.geometry());
                    calls++; eval++;
                    var state=new State(layout,result.placements());
                    if(variant==6 || variant==7) state=translate(state,stop.order(),variant==7);
                    generation+=System.nanoTime()-tic;
                    Node n=extend(parent,left,state,depth,"V681_"+variant);
                    for(var v:stop.requests()) for(var r:result.rejected()) if(v.id()==r.id())
                        audit.rejected(depth,parent.id,n.id,left,state,v,r.reason());
                    insert(map,n,stop);
                }
            }
            var nodes=new ArrayList<>(map.values());
            beam=select(nodes,depth==count-1);
            retained+=beam.size(); pruned+=nodes.size()-beam.size();
            audit.layer(depth,nodes,beam,duplicates-before,calls-oldCalls);
        }
        if(best==null || FINAL.compare(beam.getFirst(),best)<0) best=beam.getFirst();
        var current=best.steps.getFirst();
        var stop=rev.visits.getFirst();
        var errors=stop.requests().stream().filter(v->!current.ids().contains(v.id()))
                .map(v->new Rejection(v.id(),"CONFIRMED_SET_UNSATISFIED")).toList();
        var proposal=new Proposal(stop,start,current,errors,best.steps.stream().skip(1).map(State::ids).toList(),
                best.missing.size()-errors.size(),eval);
        return new Decision(proposal,new Path(rev,start,best.steps),new Stats(eval,calls,duplicates,retained,
                pruned,validated,generation,validation,System.nanoTime()-begin,best.source,limited));
    }
    private void insert(Map<Key,Node> map,Node n,Stop stop) {
        var ordered=n.last().cars().stream().sorted(Comparator.comparingLong(p->p.vehicle().id()))
            .map(p->new Placement(p.vehicle(),p.lane(),p.x(),p.z(),null)).toList();
        var key=new Key(rev,stop.order(),new State(n.last().layout(),ordered),n.missing);
        Node previous=map.putIfAbsent(key,n);
        if(previous!=null) {
            duplicates++;
            if(FINAL.compare(n,previous)<0) map.put(key,n);
        }
    }
}

