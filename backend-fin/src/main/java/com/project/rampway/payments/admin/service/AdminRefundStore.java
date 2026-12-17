package com.project.rampway.payments.admin.service;

import com.project.rampway.common.dto.AdminPage;
import com.project.rampway.common.exception.AdminRequestException;
import java.time.Instant;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

// 예약→결제→환불의 순서로 잠그며 외부 HTTP 호출과 저장 트랜잭션을 분리한다.
@Service
@Transactional(readOnly=true)
public class AdminRefundStore {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    public AdminRefundStore(JdbcTemplate jdbc,ObjectMapper json) { this.jdbc=jdbc; this.json=json; }
    static AdminRequestException conflict(String code,String text) { return new AdminRequestException(HttpStatus.CONFLICT,code,text); }
    private void authorize(long actor) {
        if(jdbc.queryForList("select id from members where id=? and role='SUPER_ADMIN' and status='ACTIVE' and deleted_at is null",Long.class,actor).isEmpty())
            throw new AdminRequestException(HttpStatus.FORBIDDEN,"FORBIDDEN","최고관리자 권한이 필요합니다.");
    }
    private static final String VIEW="select cast(jsonb_build_object('id',r.id,'paymentId',r.payment_id,'cancellationAmount',r.cancellation_amount,'cancellationFee',r.cancellation_fee,'refundAmount',r.refund_amount,'refundStatus',r.status,'reason',r.reason,'requestedAt',r.requested_at,'refundedAt',r.refunded_at,'details',r.refund_details) as text) from refunds r";
    public JsonNode detail(long actor,long id) {
        authorize(actor);
        var rows=jdbc.query(VIEW+" where r.id=?",(rs,n)->json.readTree(rs.getString(1)),id);
        if(rows.isEmpty()) throw new AdminRequestException(HttpStatus.NOT_FOUND,"REFUND_NOT_FOUND","환불을 찾을 수 없습니다.");
        return rows.getFirst();
    }
    public AdminPage<JsonNode> list(long actor,String status,int page,int size) {
        authorize(actor);
        if(page<0 || size<1 || size>100 || (status!=null && !Set.of("REQUESTED","PROCESSING","COMPLETED","FAILED","REJECTED").contains(status)))
            throw new AdminRequestException(HttpStatus.BAD_REQUEST,"INVALID_REFUND_FILTER","조회 조건을 확인해 주세요.");
        String filter=status==null ? "" : " where r.status=?";
        var args=new ArrayList<Object>(); if(status!=null) args.add(status);
        long count=jdbc.queryForObject("select count(*) from refunds r"+filter,Long.class,args.toArray());
        args.add(size); args.add((long)page*size);
        var rows=jdbc.query(VIEW+filter+" order by r.requested_at desc,r.id desc limit ? offset ?",(rs,n)->json.readTree(rs.getString(1)),args.toArray());
        return new AdminPage<>(rows,page,size,count,(int)((count+size-1)/size));
    }
    private record Locked(long reservation,long member,long payment,String key,String order,long total,String paymentStatus,String provider,long amount,long principal,long fee,String status,String source) {}
    private Locked lock(long id) {
        var ids=jdbc.query("select p.reservation_id,p.id from refunds r join payments p on p.id=r.payment_id where r.id=?",(rs,n)->new long[]{rs.getLong(1),rs.getLong(2)},id);
        if(ids.isEmpty()) throw new AdminRequestException(HttpStatus.NOT_FOUND,"REFUND_NOT_FOUND","환불을 찾을 수 없습니다.");
        long[] idsRow=ids.getFirst();
        jdbc.queryForList("select id from reservations where id=? for update",Long.class,idsRow[0]);
        jdbc.queryForList("select id from payments where id=? for update",Long.class,idsRow[1]);
        return jdbc.query("""
            select p.reservation_id,b.member_id,p.id,p.payment_key,p.order_number,p.amount,p.status,p.provider,
            r.refund_amount,r.cancellation_amount,coalesce(r.cancellation_fee,0),r.status,r.refund_details->>'source'
            from refunds r join payments p on p.id=r.payment_id join reservations b on b.id=p.reservation_id
            where r.id=? for update of r
            """,(rs,n)->new Locked(rs.getLong(1),rs.getLong(2),rs.getLong(3),rs.getString(4),rs.getString(5),rs.getLong(6),rs.getString(7),rs.getString(8),rs.getLong(9),rs.getLong(10),rs.getLong(11),rs.getString(12),rs.getString(13)),id).getFirst();
    }
    public record Attempt(long id,long paymentId,String paymentKey,String order,long total,long amount,long completedAmount,String reason,boolean send,boolean completed,Set<String> completedKeys) {}
    @Transactional
    public Attempt prepare(long actor,long id,boolean execute) {
        authorize(actor); var r=lock(id);
        if("COMPLETED".equals(r.status)) return attempt(id,r,false,true,0,Set.of());
        if(!Set.of("REQUESTED","PROCESSING","FAILED").contains(r.status)) throw conflict("REFUND_NOT_EXECUTABLE","실행할 수 없는 환불 상태입니다.");
        if(!"TOSS_PAYMENTS".equals(r.provider) || r.key==null || r.key.isBlank()) throw conflict("REFUND_PROVIDER_UNSUPPORTED","승인된 Toss 결제만 처리할 수 있습니다.");
        if(!Set.of("PAID","PARTIALLY_REFUNDED").contains(r.paymentStatus)) throw conflict("PAYMENT_NOT_REFUNDABLE","환불 가능한 결제가 아닙니다.");
        if(!Set.of("CUSTOMER_REFUND_REQUEST","RESERVATION_CANCELLATION").contains(r.source==null ? "" : r.source)) throw conflict("REFUND_SOURCE_UNSUPPORTED","환불 생성 근거를 확인해 주세요.");
        // 현재 정책의 수수료는 0원이다. 다른 정책의 과거 레코드는 자동 실행하지 않는다.
        if(r.amount<=0 || r.fee!=0 || r.principal!=r.amount) throw conflict("REFUND_POLICY_MISMATCH","환불 금액·수수료 정책을 확인해 주세요.");
        long completed=jdbc.queryForObject("select coalesce(sum(cancellation_amount),0) from refunds where payment_id=? and status='COMPLETED'",Long.class,r.payment);
        long reserved=jdbc.queryForObject("select coalesce(sum(cancellation_amount),0) from refunds where payment_id=? and id<>? and status in ('REQUESTED','PROCESSING')",Long.class,r.payment,id);
        if(r.amount>r.total-completed-reserved) throw conflict("REFUND_AMOUNT_EXCEEDS_AVAILABLE","환불 가능 잔액을 초과합니다.");
        if(jdbc.queryForObject("select count(*) from refunds where payment_id=? and id<>? and status='PROCESSING'",Long.class,r.payment,id)>0)
            throw conflict("REFUND_IN_PROGRESS","동일 결제의 다른 환불 결과를 먼저 확인해 주세요.");
        var keys=new HashSet<>(jdbc.queryForList("select refund_key from refunds where payment_id=? and status='COMPLETED' and refund_key is not null",String.class,r.payment));
        // 새 실행만 취소 POST 권한을 얻는다. PROCESSING/FAILED 재요청은 조회만 수행한다.
        boolean send=execute && "REQUESTED".equals(r.status);
        if(send) jdbc.update("update refunds set status='PROCESSING',refund_details=refund_details || jsonb_build_object('executedBy',?::bigint,'executionStartedAt',?::text),updated_at=clock_timestamp() where id=?",actor,Instant.now().toString(),id);
        return attempt(id,r,send,false,completed,keys);
    }
    private Attempt attempt(long id,Locked r,boolean send,boolean done,long completed,Set<String> keys) {
        return new Attempt(id,r.payment,r.key,r.order,r.total,r.amount,completed,"RampWay refund #"+id,send,done,keys);
    }
    // 취소 POST를 보내기 전에 끝난 실패에만 실행 권한을 반환한다. 전송 후 실패에는 절대 호출하지 않는다.
    @Transactional
    public void releaseUnsent(long actor,Attempt attempt) {
        authorize(actor); var r=lock(attempt.id);
        if(attempt.send && "PROCESSING".equals(r.status))
            jdbc.update("update refunds set status='REQUESTED',refund_details=refund_details || jsonb_build_object('preflightFailedAt',?::text),updated_at=clock_timestamp() where id=?",Instant.now().toString(),attempt.id);
    }
    @Transactional
    public void complete(long actor,Attempt attempt,AdminRefundGateway.Cancel cancel) {
        authorize(actor); var r=lock(attempt.id);
        if("COMPLETED".equals(r.status)) return;
        if(!Set.of("PROCESSING","FAILED").contains(r.status) || r.payment!=attempt.paymentId || r.amount!=attempt.amount || !Objects.equals(r.key,attempt.paymentKey))
            throw conflict("REFUND_STATE_CHANGED","환불 데이터가 변경되었습니다.");
        if(jdbc.queryForObject("select count(*) from refunds where refund_key=? and id<>?",Long.class,cancel.transactionKey(),attempt.id)>0)
            throw conflict("REFUND_TRANSACTION_CONFLICT","다른 환불에 연결된 거래입니다.");
        jdbc.update("""
            update refunds set status='COMPLETED',refund_key=?,refunded_at=?,
            refund_details=refund_details || jsonb_build_object('completedBy',?::bigint,'completedAt',?::text),updated_at=clock_timestamp() where id=?
            """,cancel.transactionKey(),java.sql.Timestamp.from(cancel.canceledAt().toInstant()),actor,Instant.now().toString(),attempt.id);
        long total=jdbc.queryForObject("select coalesce(sum(refund_amount),0) from refunds where payment_id=? and status='COMPLETED'",Long.class,r.payment);
        if(total>r.total) throw conflict("REFUND_AMOUNT_EXCEEDS_AVAILABLE","환불 누적 금액을 확인해 주세요.");
        jdbc.update("update payments set status=?,updated_at=clock_timestamp() where id=?",total==r.total ? "REFUNDED" : "PARTIALLY_REFUNDED",r.payment);
        if(r.member!=0) jdbc.update("""
            update members set notifications=coalesce(notifications,'[]'::jsonb) || jsonb_build_array(jsonb_build_object(
            'id',?::text,'type','REFUND_COMPLETED','title','환불이 완료됐어요.','createdAt',?::text,'readAt',null,'targetType','RESERVATION','targetId',?::text))
            where id=? and status='ACTIVE' and deleted_at is null
            """,UUID.randomUUID().toString(),Instant.now().toString(),Long.toString(r.reservation),r.member);
    }
    @Transactional
    public JsonNode reject(long actor,long id,String reason) {
        authorize(actor);
        if(reason==null || reason.isBlank() || reason.length()>2000) throw new AdminRequestException(HttpStatus.BAD_REQUEST,"INVALID_REJECTION_REASON","반려 사유는 1~2000자입니다.");
        var r=lock(id);
        if(!"REQUESTED".equals(r.status) || !"CUSTOMER_REFUND_REQUEST".equals(r.source)) throw conflict("REFUND_NOT_REJECTABLE","실행 전인 고객 금액 조정 요청만 반려할 수 있습니다.");
        jdbc.update("update refunds set status='REJECTED',refund_details=refund_details || jsonb_build_object('rejectedBy',?::bigint,'rejectionReason',?::text,'rejectedAt',?::text),updated_at=clock_timestamp() where id=?",actor,reason.strip(),Instant.now().toString(),id);
        return detail(actor,id);
    }
}