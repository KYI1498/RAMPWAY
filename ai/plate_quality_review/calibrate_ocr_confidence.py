"""정답이 있는 별도 데이터로 OCR 신뢰도 보정과 검증(이진 완전일치)을 수행한다."""
import argparse,csv,json,math
from pathlib import Path

def read_csv(path):
    records=[]
    with Path(path).open(encoding='utf-8-sig',newline='') as f:
        reader=csv.DictReader(f)
        if not {'confidence','correct'} <= set(reader.fieldnames or []):
            raise ValueError('CSV에 confidence와 correct(0 또는 1) 열이 필요합니다.')
        for line,row in enumerate(reader,2):
            try:
                score=float(row['confidence']);correct=int(row['correct'])
                if not math.isfinite(score) or not 0 <= score <= 1 or correct not in (0,1): raise ValueError()
            except (TypeError,ValueError):
                raise ValueError(f'{path}:{line}의 confidence 또는 correct 값이 올바르지 않습니다.') from None
            records.append((score,correct))
    if not records: raise ValueError(f'비어 있는 CSV: {path}')
    return records

def fit_isotonic(records):
    groups={}
    for x,y in records:
        count,good=groups.get(x,(0,0));groups[x]=(count+1,good+y)
    blocks=[]
    for x,(count,good) in sorted(groups.items()):
        blocks.append({'lo':x,'hi':x,'count':count,'good':good})
        while len(blocks)>1 and blocks[-2]['good']/blocks[-2]['count'] > blocks[-1]['good']/blocks[-1]['count']:
            b=blocks.pop();a=blocks.pop()
            blocks.append({'lo':a['lo'],'hi':b['hi'],'count':a['count']+b['count'],'good':a['good']+b['good']})
    return [{'lo':b['lo'],'hi':b['hi'],'probability':b['good']/b['count'],'count':b['count']} for b in blocks]

def predict(blocks,score):
    # 블록 사이 경계의 중간값으로 구간을 나눈 단조 계단 함수
    for i,b in enumerate(blocks[:-1]):
        if score <= (b['hi']+blocks[i+1]['lo'])/2:return b['probability']
    return blocks[-1]['probability']

def evaluate(records,blocks,bins=10):
    counts=[0]*bins; probs=[0.]*bins; correct=[0]*bins
    brier=0.
    for score,y in records:
        p=predict(blocks,score);brier+=(p-y)**2
        i=min(bins-1,int(p*bins));counts[i]+=1;probs[i]+=p;correct[i]+=y
    out=[];ece=0.
    for i,n in enumerate(counts):
        if n:
            avg=probs[i]/n;acc=correct[i]/n;ece+=n/len(records)*abs(avg-acc)
            out.append({'bin':i,'count':n,'mean_probability':avg,'accuracy':acc})
    return {'count':len(records),'brier':brier/len(records),'ece':ece,'bins':out}

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('--fit',type=Path,required=True,help='보정 학습 CSV: confidence,correct')
    p.add_argument('--eval',type=Path,required=True,help='별도 정답 검증 CSV: confidence,correct')
    p.add_argument('--output',type=Path,required=True,help='출력 JSON 파일')
    p.add_argument('--model-id',required=True,help='점수와 맞는 OCR 모델 및 전처리 정책 식별자')
    args=p.parse_args()
    if args.fit.resolve()==args.eval.resolve():p.error('보정 학습과 검증에는 서로 다른 파일을 사용하세요.')
    fit=read_csv(args.fit);test=read_csv(args.eval)
    blocks=fit_isotonic(fit)
    result={'method':'isotonic_step','model_id':args.model_id,'fit_count':len(fit),
            'blocks':blocks,'holdout':evaluate(test,blocks),
            'note':'독립된 차량/촬영 세션인지 사용자가 확인해야 합니다. 샘플 수와 분포에 따라 신뢰도가 달라집니다.'}
    args.output.parent.mkdir(parents=True,exist_ok=True)
    if args.output.exists():raise FileExistsError(f'기존 파일을 덮어쓰지 않습니다: {args.output}')
    with args.output.open('x',encoding='utf8') as f:json.dump(result,f,ensure_ascii=False,indent=2)
    print(json.dumps(result['holdout'],ensure_ascii=False,indent=2))
    print(f'보정 결과 저장: {args.output} (일반화는 독립 데이터로 추가 확인 필요)')
if __name__=='__main__': main()
