package com.project.rampway.members.admin.service;

import com.project.rampway.common.dto.AdminPage;
import com.project.rampway.common.exception.AdminRequestException;
import java.time.*;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

// 고객 저장 계약을 유지하며 관리자 답변과 심사를 회원 행 잠금으로 직렬화한다.
@Service
@Transactional(readOnly = true, isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
public class AdminCustomerCareService {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    public AdminCustomerCareService(JdbcTemplate jdbc, ObjectMapper json) { this.jdbc=jdbc; this.json=json; }

    private void authorize(long actor, boolean lock) {
        var allowed=jdbc.queryForList("select id from members where id=? and role='SUPER_ADMIN' and status='ACTIVE' and deleted_at is null" + (lock ? " for update" : ""), Long.class, actor);
        if(allowed.isEmpty()) throw error(HttpStatus.FORBIDDEN,"FORBIDDEN","최고관리자 권한이 필요합니다.");
    }
    private static AdminRequestException error(HttpStatus status,String code,String message) { return new AdminRequestException(status,code,message); }
    private static final String INQUIRIES=" from members m cross join lateral jsonb_array_elements(m.inquiries) with ordinality i(payload,position) where m.role='USER' and m.deleted_at is null";
    private static final String APPLICATIONS=" from members m where m.role='USER' and m.deleted_at is null and m.island_resident_application is not null and m.island_resident_application->>'applicationId' is not null";
    private static final String MEMBER="jsonb_build_object('memberId',m.id,'memberName',m.name,'loginId',m.login_id)";
    public AdminPage<JsonNode> list(long actor,boolean resident,String status,int page,int size) {
        authorize(actor,false);
        if(page<0 || size<1 || size>100) throw error(HttpStatus.BAD_REQUEST,"INVALID_PAGE","페이지 범위를 확인해 주세요.");
        if(status!=null && !(resident ? Set.of("PENDING","APPROVED","REJECTED") : Set.of("RECEIVED","ANSWERED")).contains(status))
            throw error(HttpStatus.BAD_REQUEST,"INVALID_STATUS","상태를 확인해 주세요.");
        String payload=resident ? "m.island_resident_application" : "i.payload";
        String from=(resident ? APPLICATIONS : INQUIRIES)+(status==null ? "" : " and "+payload+"->>'status'=?");
        var args=new ArrayList<Object>(); if(status!=null) args.add(status);
        long count=jdbc.queryForObject("select count(*)"+from,Long.class,args.toArray());
        args.add(size); args.add((long)page*size);
        var rows=jdbc.query("select cast("+MEMBER+" || "+payload+" as text)"+from+" order by "+payload+"->>'"+(resident ? "submittedAt" : "createdAt")+"' desc,m.id desc"+(resident ? "" : ",i.position desc")+" limit ? offset ?",(rs,n)->json.readTree(rs.getString(1)),args.toArray());
        return new AdminPage<>(rows,page,size,count,(int)((count+size-1)/size));
    }
    public JsonNode detail(long actor,boolean resident,UUID id) { authorize(actor,false); return find(resident,id,false); }
    private JsonNode find(boolean resident,UUID id,boolean lock) {
        String payload=resident ? "m.island_resident_application" : "i.payload";
        String extra=resident ? " || jsonb_build_object('eligibility',m.island_resident_verification,'evidenceAvailable',m.island_resident_evidence is not null)" : "";
        var rows=jdbc.query("select cast("+MEMBER+" || "+payload+extra+" as text)"+(resident ? APPLICATIONS : INQUIRIES)+" and "+payload+"->>'"+(resident ? "applicationId" : "id")+"'=?"+(lock ? " for update of m" : ""),(rs,n)->json.readTree(rs.getString(1)),id.toString());
        if(rows.isEmpty()) throw error(HttpStatus.NOT_FOUND,resident ? "RESIDENT_APPLICATION_NOT_FOUND" : "INQUIRY_NOT_FOUND","대상을 찾을 수 없습니다.");
        return rows.getFirst();
    }
    @Transactional(isolation = org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    public JsonNode answer(long actor,UUID id,String content) {
        authorize(actor,true);
        if(content==null || content.isBlank() || content.length()>5000) throw error(HttpStatus.BAD_REQUEST,"INVALID_ANSWER","답변은 1~5000자입니다.");
        var row=find(false,id,true);
        if(!"RECEIVED".equals(row.path("status").asText())) throw error(HttpStatus.CONFLICT,"INQUIRY_ALREADY_ANSWERED","이미 답변된 문의입니다.");
        String at=Instant.now().toString();
        var answer=json.createObjectNode().put("content",content.strip()).put("createdAt",at);
        var note=notification("INQUIRY_ANSWERED","문의에 답변이 등록됐어요.","INQUIRY",id,at);
        jdbc.update("""
            update members m set inquiries=(select jsonb_agg(case when v->>'id'=? then v || jsonb_build_object('status','ANSWERED','answer',?::jsonb,'answeredBy',?::bigint) else v end order by ord)
            from jsonb_array_elements(m.inquiries) with ordinality a(v,ord)), notifications=coalesce(notifications,'[]'::jsonb) || jsonb_build_array(?::jsonb),updated_at=clock_timestamp() where id=?
            """,id.toString(),answer.toString(),actor,note.toString(),row.path("memberId").asLong());
        return find(false,id,false);
    }
    @Transactional(isolation = org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    public JsonNode review(long actor,UUID id,boolean approve,LocalDate validUntil,String reason) {
        authorize(actor,true);
        validateDecision(approve,validUntil,reason);
        var row=find(true,id,true);
        if(!"PENDING".equals(row.path("status").asText())) throw error(HttpStatus.CONFLICT,"RESIDENT_ALREADY_REVIEWED","이미 심사된 신청입니다.");
        if(approve && !row.path("evidenceAvailable").asBoolean()) throw error(HttpStatus.CONFLICT,"RESIDENT_EVIDENCE_REQUIRED","증빙 제출이 필요합니다.");
        long port=row.path("portId").asLong();
        if(approve && jdbc.queryForObject("select count(*) from ports where id=? and status='ACTIVE'",Long.class,port)==0)
            throw error(HttpStatus.CONFLICT,"INVALID_RESIDENT_PORT","활성 항구가 아닙니다.");
        String at=Instant.now().toString();
        var decision=json.createObjectNode().put("status",approve ? "APPROVED" : "REJECTED").put("reviewedAt",at).put("reviewedBy",actor);
        if(approve) decision.putNull("rejectionReason"); else decision.put("rejectionReason",reason.strip());
        var proof=json.createObjectNode().put("portId",port).put("validUntil",validUntil==null ? null : validUntil.toString()).put("verifiedAt",at).put("verifiedBy",actor);
        var note=notification("RESIDENT_"+(approve ? "APPROVED" : "REJECTED"),approve ? "도서민 인증이 승인됐어요." : "도서민 인증이 반려됐어요.","RESIDENT_VERIFICATION",id,at);
        jdbc.update("""
            update members set island_resident_application=island_resident_application || ?::jsonb,
            island_resident_verification=case when ? then ?::jsonb else island_resident_verification end,
            notifications=coalesce(notifications,'[]'::jsonb) || jsonb_build_array(?::jsonb),updated_at=clock_timestamp() where id=?
            """,decision.toString(),approve,proof.toString(),note.toString(),row.path("memberId").asLong());
        return find(true,id,false);
    }
    static void validateDecision(boolean approve,LocalDate until,String reason) {
        if(approve && (until==null || until.isBefore(LocalDate.now(ZoneId.of("Asia/Seoul")))))
            throw error(HttpStatus.BAD_REQUEST,"INVALID_VALID_UNTIL","유효기간은 한국 시간 기준 오늘 이후여야 합니다.");
        if(!approve && (reason==null || reason.isBlank() || reason.length()>2000))
            throw error(HttpStatus.BAD_REQUEST,"INVALID_REJECTION_REASON","반려 사유는 1~2000자입니다.");
    }
    private JsonNode notification(String type,String title,String target,UUID id,String at) {
        return json.createObjectNode().put("id",UUID.randomUUID().toString()).put("type",type).put("title",title).put("createdAt",at).putNull("readAt").put("targetType",target).put("targetId",id.toString());
    }
}