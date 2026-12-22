package com.project.rampway.stowage.v74.search;

import com.project.rampway.stowage.v74.*;

import com.project.rampway.stowage.v74.geometry.DeckGeometry;
import com.project.rampway.stowage.v74.geometry.DeckObstacle;
import com.project.rampway.stowage.v74.geometry.HeightZone;
import com.project.rampway.stowage.v74.geometry.V671Layout;
import com.project.rampway.stowage.v74.geometry.V681Layout;
import com.project.rampway.stowage.v74.geometry.V68Layout;
import com.project.rampway.stowage.v74.model.PlacementStrategy;
import com.project.rampway.stowage.v74.model.LoadingGroupPolicy;
import com.project.rampway.stowage.v74.balance.BalanceObjective;
import com.project.rampway.stowage.v74.balance.BalancePolicy;
import com.project.rampway.stowage.v74.validation.PlacementValidator;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;

/** 중복을 제거한 차선 후보를 폭넓게 탐색하며 유효한 기존 계획을 보존한다. */
public final class RecoveryPlanner {
    public record Seed(CasingPlanner.LayoutPlan plan, List<StowageEngine.Vehicle> inputSnapshot,
                       LoadingGroupPolicy policy) {
        public Seed {
            Objects.requireNonNull(plan); inputSnapshot=List.copyOf(inputSnapshot); Objects.requireNonNull(policy);
        }
    }
    public record Stage(int budget, int evaluated, int valid, int invalid, int duplicate,
                        boolean limitReached, String status, String seedStatus, String source,
                        long setupNanos, long stageNanos, long cumulativeNanos, long validationNanos,
                        CasingPlanner.LayoutPlan best) {}
    public record Refinement(int evaluated, int valid, int invalid, boolean limitReached,
                             long elapsedNanos, CasingPlanner.LayoutPlan best) {}
    private record Pattern(StowageEngine.Deck deck,int bound) {}

    private final LoadingGroupPolicy policy;
    private final double referenceWeightKg;
    public RecoveryPlanner(LoadingGroupPolicy policy,double referenceWeightKg) {
        this.policy=Objects.requireNonNull(policy);
        if(!Double.isFinite(referenceWeightKg)||referenceWeightKg<=0)throw new IllegalArgumentException("Invalid reference weight");
        this.referenceWeightKg=referenceWeightKg;
    }
    public Session begin(StowageEngine.Deck deck,int stop,List<StowageEngine.Vehicle> input,
                         List<DeckObstacle> obstacles,PlacementStrategy strategy,BalanceObjective objective,
                         boolean fixedSet,Seed seed) {
        return begin(deck,stop,input,obstacles,strategy,objective,fixedSet,seed,V68Layout.stern(deck));
    }
    /** Explicit height-zone configuration; use heightOff only for historical comparison. */
    public Session begin(StowageEngine.Deck deck,int stop,List<StowageEngine.Vehicle> input,
                         List<DeckObstacle> obstacles,PlacementStrategy strategy,BalanceObjective objective,
                         boolean fixedSet,Seed seed,List<HeightZone> heightZones) {
        return begin(deck,stop,input,obstacles,strategy,objective,fixedSet,seed,heightZones,Set.of());
    }
    /** Required IDs represent explicitly confirmed vehicles; priority classification alone is not confirmation. */
    public Session begin(StowageEngine.Deck deck,int stop,List<StowageEngine.Vehicle> input,
                         List<DeckObstacle> obstacles,PlacementStrategy strategy,BalanceObjective objective,
                         boolean fixedSet,Seed seed,List<HeightZone> heightZones,Set<Long> requiredIds) {
        return new Session(deck,stop,input,obstacles,strategy,objective,fixedSet,seed,heightZones,requiredIds);
    }

    /** 이미 선적된 차량은 기존 기하와 좌표를 고정한 채 신규 차량만 배치한다. */
    public CasingPlanner.LayoutPlan next(CasingPlanner.LayoutPlan previous, int stop,
                                         List<StowageEngine.Placement> fixed,
                                         List<StowageEngine.Vehicle> arrivals,
                                         PlacementStrategy strategy, BalanceObjective objective) {
        return next(previous,stop,fixed,arrivals,strategy,objective,V68Layout.stern(previous.plan().deck()));
    }
    public CasingPlanner.LayoutPlan next(CasingPlanner.LayoutPlan previous, int stop,
                                         List<StowageEngine.Placement> fixed,
                                         List<StowageEngine.Vehicle> arrivals,
                                         PlacementStrategy strategy, BalanceObjective objective,
                                         List<HeightZone> heightZones) {
        Objects.requireNonNull(previous);
        var deck=previous.plan().deck();
        var geometry = new DeckGeometry(previous.geometry().laneCenters(), previous.geometry().obstacles(), heightZones);
        try {
            V671Layout.validateDeck(deck);
            geometry.validateFor(deck);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("INCOMPATIBLE_FIXED_LAYOUT: " + ex.getMessage(), ex);
        }
        return new CasingPlanner(policy,1,referenceWeightKg).next(
                new CasingPlanner.LayoutPlan(previous.plan(), geometry),stop,fixed,arrivals,strategy,objective,heightZones);
    }

    /** 모든 예산은 누적 엔진 호출 횟수다. advance는 이전 탐색에서 이어 실행한다. */
    public final class Session {
        private final StowageEngine.Deck base;
        private final int stop;
        private final List<StowageEngine.Vehicle> vehicles;
        private final List<DeckObstacle> obstacles;
        private final List<HeightZone> heightZones;
        private final BalanceObjective objective;
        private final PlacementStrategy strategy;
        private final boolean fixedSet;
        private final Set<Long> requiredIds;
        private final PlacementValidator validator;
        private final CasingPlanner helper;
        private final List<StowageEngine> engines;
        private final List<Pattern> patterns;
        private final Map<Integer,List<List<Double>>> centerCache=new HashMap<>();
        private final Set<String> seenPlans=new HashSet<>();
        private CasingPlanner.LayoutPlan best;
        private CasingPlanner.LayoutPlan repairSource;
        private String source="NONE",seedStatus="NONE";
        private int evaluated,valid,invalid,duplicate,index,layer;
        private long setupNanos,cumulativeNanos,validationNanos;
        private boolean exhausted;

        private Session(StowageEngine.Deck base,int stop,List<StowageEngine.Vehicle> input,
                        List<DeckObstacle> obstacles,PlacementStrategy strategy,BalanceObjective objective,
                        boolean fixedSet,Seed seed,List<HeightZone> heightZones,Set<Long> requiredIds) {
            long setupStart=System.nanoTime();
            this.base=Objects.requireNonNull(base);this.stop=stop;this.vehicles=List.copyOf(input);
            this.obstacles=List.copyOf(obstacles);this.heightZones=List.copyOf(heightZones);this.objective=Objects.requireNonNull(objective);
            this.strategy=Objects.requireNonNull(strategy);this.fixedSet=fixedSet;
            var inputIds=new HashSet<Long>();
            for(var vehicle:vehicles) if(!inputIds.add(vehicle.id())) throw new IllegalArgumentException("Duplicate input ID");
            this.requiredIds=fixedSet ? Set.copyOf(inputIds) : Set.copyOf(requiredIds);
            if(!inputIds.containsAll(this.requiredIds)) throw new IllegalArgumentException("Required ID not in input");
            V671Layout.validateDeck(base);
            this.validator=new PlacementValidator(policy);
            this.helper=new CasingPlanner(policy,1,referenceWeightKg);
            if (strategy == PlacementStrategy.AUTO) {
                var ordered = new ArrayList<StowageEngine>();
                ordered.addAll(helper.engines(PlacementStrategy.CAPACITY_FIRST, vehicles, stop));
                ordered.addAll(helper.engines(PlacementStrategy.BALANCE_FIRST, vehicles, stop));
                this.engines=variants(base,ordered,this.requiredIds);
            } else {
                this.engines=variants(base,helper.engines(strategy,vehicles,stop),this.requiredIds);
            }
            var patternsRaw=CasingPlanner.patterns(base,vehicles);
            this.patterns=orderedPatterns(base,vehicles,patternsRaw);
            if(seed!=null) loadSeed(seed);
            setupNanos=System.nanoTime()-setupStart;
        }
        private void loadSeed(Seed seed) {
            if(!policy.equals(seed.policy()) || !sameInput(vehicles,seed.inputSnapshot())
                    || !samePhysicalDeck(base,seed.plan().plan().deck()))
                throw new IllegalArgumentException("Seed input, policy or deck differs");
            var old=seed.plan();
            var geometry=new DeckGeometry(old.geometry().laneCenters(),obstacles,heightZones);
            DynamicPlanner.Plan plan = null;
            try {
                var oldDeck = old.plan().deck();
                var currentDeck = new StowageEngine.Deck(base.width(), base.length(), base.height(),
                        base.maneuver(), base.gap(), base.wall(), base.maxKg(), oldDeck.widths());
                var oldResult = old.plan().result();
                plan = new DynamicPlanner.Plan(currentDeck, new StowageEngine.Result(
                        List.copyOf(oldResult.placements()), List.copyOf(oldResult.rejected()), oldResult.kg(), oldResult.momentKgM()));
                geometry.validateFor(plan.deck());
                long validationStart=System.nanoTime();
                try { validator.validate(plan,stop,List.of(),vehicles,geometry); }
                finally { validationNanos+=System.nanoTime()-validationStart; }
                if(!containsRequired(plan)) throw new IllegalStateException("Required vehicles missing");
                var validSeed=new CasingPlanner.LayoutPlan(plan,geometry);
                if(best==null || helper.better(plan,best.plan(),objective,stop)) {
                    best=validSeed;source="VALIDATED_SEED";seedStatus="ACCEPTED";
                } else {
                    seedStatus="VALID_NOT_BETTER";
                }
                seenPlans.add(signature(validSeed));
            } catch(IllegalStateException|IllegalArgumentException ex) {
                // OPEN 기준이 장애물에 충돌하면 보존하지 않고 같은 차선에서 새로운 위치를 시도한다.
                seedStatus="REJECTED_CONSTRAINT";
                // Reuse only the geometry for a newly counted search, never the invalid coordinates.
                repairSource = null;
                if (plan != null) {
                    try {
                        geometry.validateFor(plan.deck());
                        repairSource = new CasingPlanner.LayoutPlan(plan, geometry);
                    } catch (IllegalArgumentException ignored) {
                        seedStatus = "REJECTED_GEOMETRY";
                    }
                }
            }
        }
        public synchronized String seedStatus() { return seedStatus; }
        /** 외부 후보를 현재 입력과 제약으로 다시 검증한 뒤 기존 best-so-far와 비교한다. */
        public synchronized void offerSeed(Seed seed) {
            loadSeed(Objects.requireNonNull(seed));
        }
        public synchronized Stage advance(int targetBudget) {
            if(targetBudget<evaluated||targetBudget<1)throw new IllegalArgumentException("Budget must be cumulative and positive");
            long start=System.nanoTime();
            while(evaluated<targetBudget&&!exhausted) {
                if(repairSource!=null) {
                    var seed=repairSource;repairSource=null;
                    evaluate(seed.plan().deck(),seed.geometry(),engines.getFirst(),"REPAIR");
                    continue;
                }
                if(patterns.isEmpty()){exhausted=true;break;}
                int centerIndex=layer/engines.size(),engineIndex=layer%engines.size();
                // V6.6은 중심 0, 좌/우 여유 이동 다음에 대칭 2.5mm 후보를 생성한다.
                int actualCenter=centerIndex==1?3:centerIndex==3?1:centerIndex;
                var pattern=patterns.get(index);
                var centers=centerCache.computeIfAbsent(index,k->CasingPlanner.centers(pattern.deck()));
                if(actualCenter<centers.size()) {
                    var geometry=new DeckGeometry(centers.get(actualCenter),obstacles,heightZones);
                    evaluate(pattern.deck(),geometry,engines.get(engineIndex),"BREADTH");
                }
                index++;
                if(index==patterns.size()){index=0;layer++;if(layer>=engines.size()*17)exhausted=true;}
            }
            long stage=System.nanoTime()-start;cumulativeNanos+=stage;
            boolean limit=!exhausted;
            String status=best==null?(fixedSet?(limit?"SEARCH_LIMIT_NO_FULL_SET":"NO_FULL_SET"):(limit?"NOT_FOUND_WITHIN_BUDGET":"NOT_FOUND")):(limit?"BEST_SO_FAR":"EXHAUSTED_BEST");
            return new Stage(targetBudget,evaluated,valid,invalid,duplicate,limit,status,seedStatus,source,setupNanos,stage,cumulativeNanos,validationNanos,best);
        }
        /** 수용 집합을 확정해 별도 균형 탐색 세션을 만든다. 기존 차량은 임의로 제외하지 않는다. */
        public synchronized Session lockSelected() {
            return lockSelected(objective);
        }
        public synchronized Session lockSelected(BalanceObjective fixedObjective) {
            if(best==null)throw new IllegalStateException("No admission candidate to lock");
            var plan=best.plan();var result=plan.result();
            var accepted=result.placements().stream().map(StowageEngine.Placement::vehicle).toList();
            var fixedPlan=new DynamicPlanner.Plan(plan.deck(),new StowageEngine.Result(
                    result.placements(),List.of(),result.kg(),result.momentKgM()));
            return begin(base,stop,accepted,obstacles,strategy,Objects.requireNonNull(fixedObjective),true,
                    new Seed(new CasingPlanner.LayoutPlan(fixedPlan,best.geometry()),accepted,policy),heightZones);
        }
        /** 확정된 동일 차량 집합에서 Z 좌표만 조정한다. 제안 수는 엔진 호출 예산과 별도로 집계한다. */
        public synchronized Refinement refineSelected(int stepMm,int maxPasses,int maxProposals) {
            if(best==null)throw new IllegalStateException("No candidate to refine");
            if(stepMm<=0||maxPasses<0||maxProposals<=0)throw new IllegalArgumentException("Invalid refinement limits");
            long start=System.nanoTime();int tested=0,accepted=0,rejected=0;boolean limited=false;
            var seen=new HashSet<String>();
            search:
            for(int pass=0;pass<maxPasses;pass++) {
                boolean changed=false;
                for(int i=0;i<best.plan().result().placements().size();i++) {
                    var current=best;var deck=current.plan().deck();var placement=current.plan().result().placements().get(i);
                    double low=deck.maneuver()+deck.wall()+placement.vehicle().length()/2.0;
                    double high=current.geometry().heightRestrictedEnd(placement.x(),placement.vehicle(),
                            current.geometry().accessibleEnd(deck,placement.x(),placement.vehicle().width()))-placement.vehicle().length()/2.0;
                    if(low>high)continue;
                    var positions=new java.util.LinkedHashSet<Double>();positions.add(high);positions.add(low);
                    positions.add(Math.max(low,Math.min(high,BalancePolicy.targetZ(deck))));
                    double otherMoment=current.plan().result().placements().stream().filter(p->p.vehicle().id()!=placement.vehicle().id())
                            .mapToDouble(p->p.vehicle().kg()*(p.z()-BalancePolicy.targetZ(deck))).sum();
                    positions.add(Math.max(low,Math.min(high,BalancePolicy.targetZ(deck)-otherMoment/placement.vehicle().kg())));
                    for(double z=low;z<=high;z+=stepMm)positions.add(z);
                    for(double z:positions){
                        var list=new ArrayList<>(current.plan().result().placements());
                        list.set(i,new StowageEngine.Placement(placement.vehicle(),placement.lane(),placement.x(),z,placement.loadingOrder()));
                        var old=current.plan().result();var trial=new DynamicPlanner.Plan(deck,new StowageEngine.Result(List.copyOf(list),old.rejected(),old.kg(),old.momentKgM()));
                        var candidate=new CasingPlanner.LayoutPlan(trial,current.geometry());
                        if(!seen.add(signature(candidate)))continue;
                        if(tested>=maxProposals){limited=true;break search;}
                        tested++;long validationStart=System.nanoTime();
                        try {validator.validate(trial,stop,List.of(),vehicles,current.geometry());accepted++;}
                        catch(IllegalStateException|IllegalArgumentException ex){rejected++;continue;}
                        finally {validationNanos+=System.nanoTime()-validationStart;}
                        if(helper.better(trial,best.plan(),objective,stop)){best=candidate;source="SAME_SET_REFINEMENT";changed=true;}
                    }
                }
                if(!changed)break;
            }
            return new Refinement(tested,accepted,rejected,limited,System.nanoTime()-start,best);
        }
        private boolean containsRequired(DynamicPlanner.Plan plan) {
            var seen=new HashSet<Long>();
            for(var p:plan.result().placements()) if(!seen.add(p.vehicle().id()))return false;
            return seen.containsAll(requiredIds) && (!fixedSet || seen.size()==vehicles.size());
        }
        private void evaluate(StowageEngine.Deck deck,DeckGeometry geometry,StowageEngine engine,String origin) {
            evaluated++;
            var result=engine.plan(deck,stop,List.of(),vehicles,geometry);
            var candidate=new DynamicPlanner.Plan(deck,result);
            long begin=System.nanoTime();
            try {validator.validate(candidate,stop,List.of(),vehicles,geometry);}
            catch(IllegalStateException|IllegalArgumentException ex){invalid++;validationNanos+=System.nanoTime()-begin;return;}
            validationNanos+=System.nanoTime()-begin;valid++;
            if(!containsRequired(candidate))return;
            var wrapped=new CasingPlanner.LayoutPlan(candidate,geometry);
            if(!seenPlans.add(signature(wrapped))){duplicate++;return;}
            // 수용 집합이 다르면 기존 수용 비교를, 동일 집합이면 선택된 균형 목표를 사용한다.
            if(best==null||helper.better(candidate,best.plan(),objective,stop)){best=wrapped;source=origin;}
        }
    }
    private static List<StowageEngine> variants(StowageEngine.Deck deck,List<StowageEngine> original,Set<Long> required) {
        var result=new ArrayList<StowageEngine>();
        int count=(deck.width()==V681Layout.WIDTH_MM && deck.length()==V681Layout.LENGTH_MM)?4:1;
        for(int variant=0;variant<count;variant++) for(var engine:original) result.add(engine.withRequired(required).withOrdering(variant));
        return List.copyOf(result);
    }
    private static List<Pattern> orderedPatterns(StowageEngine.Deck base,List<StowageEngine.Vehicle> vehicles,List<List<Integer>> raw) {
        var groups=new TreeMap<Integer,List<Pattern>>(Comparator.reverseOrder());
        for(var widths:raw){
            var d=new StowageEngine.Deck(base.width(),base.length(),base.height(),base.maneuver(),base.gap(),base.wall(),base.maxKg(),widths);
            int covered=(int)vehicles.stream().filter(v->widths.stream().anyMatch(w->w>=v.width())&&v.height()<=base.height()).count();
            int optimistic=0;
            for(int width:widths){
                var lengths=vehicles.stream().filter(v->v.width()<=width&&v.height()<=base.height()).map(StowageEngine.Vehicle::length).sorted().toList();
                int used=0;for(int len:lengths){int next=used+(used==0?0:base.gap())+len;if(next>base.length()-base.maneuver()-2*base.wall())break;used=next;optimistic++;}
            }
            groups.computeIfAbsent(widths.size(),x->new ArrayList<>()).add(new Pattern(d,Math.min(covered,optimistic)));
        }
        for(var list:groups.values())list.sort(Comparator.comparingInt(Pattern::bound).reversed().thenComparing(p->p.deck().widths().toString()));
        var result=new ArrayList<Pattern>();var cursor=new HashMap<Integer,Integer>();
        // 5/4/3차선을 자주 교대해 한 차선 수가 초반 예산을 독점하지 않도록 한다.
        int[] cycle={5,4,3,5,4,3,2,5,4,3,1};boolean found;
        do {found=false;for(int count:cycle){var list=groups.get(count);int i=cursor.getOrDefault(count,0);if(list!=null&&i<list.size()){result.add(list.get(i));cursor.put(count,i+1);found=true;}}}while(found);
        return List.copyOf(result);
    }
    private static boolean sameInput(List<StowageEngine.Vehicle> a,List<StowageEngine.Vehicle> b) {
        if(a.size()!=b.size())return false;
        var map=new HashMap<Long,StowageEngine.Vehicle>();for(var v:a)if(map.put(v.id(),v)!=null)return false;
        var seen=new HashSet<Long>();for(var v:b)if(!seen.add(v.id())||!v.equals(map.get(v.id())))return false;
        return true;
    }
    private static boolean samePhysicalDeck(StowageEngine.Deck a,StowageEngine.Deck b) {
        return a.width()==b.width()&&a.length()==b.length()&&a.height()==b.height()&&a.maneuver()==b.maneuver()
                &&a.gap()==b.gap()&&Double.compare(a.maxKg(),b.maxKg())==0;
    }
    private static DynamicPlanner.Plan copyPlan(DynamicPlanner.Plan plan) {
        var r=plan.result();return new DynamicPlanner.Plan(plan.deck(),new StowageEngine.Result(List.copyOf(r.placements()),List.copyOf(r.rejected()),r.kg(),r.momentKgM()));
    }
    private static String signature(CasingPlanner.LayoutPlan candidate) {
        var p=candidate.plan();var b=new StringBuilder().append(p.deck().widths()).append(candidate.geometry().laneCenters());
        p.result().placements().stream().sorted(Comparator.comparingLong(x->x.vehicle().id())).forEach(x->b.append('|').append(x.vehicle().id()).append(':').append(x.lane()).append(':').append(Double.doubleToLongBits(x.x())).append(':').append(Double.doubleToLongBits(x.z())).append(':').append(x.loadingOrder())
                .append(':').append(x.vehicle().board()).append(':').append(x.vehicle().exit())
                .append(':').append(x.vehicle().length()).append(':').append(x.vehicle().width())
                .append(':').append(Double.doubleToLongBits(x.vehicle().kg())));
        return b.toString();
    }
}
