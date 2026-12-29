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
    private final com.project.rampway.members.service.ResidentEvidenceService evidence;
    public AdminCustomerCareService(JdbcTemplate jdbc, ObjectMapper json,
            com.project.rampway.members.service.ResidentEvidenceService evidence) {
        this.jdbc=jdbc; this.json=json; this.evidence=evidence;
    }

    private void authorize(long actor, boolean lock) { authorize(actor, lock, false); }
    private void authorize(long actor, boolean lock, boolean inquiry) {
        String roles = inquiry ? "role in ('ADMIN','SUPER_ADMIN')" : "role='SUPER_ADMIN'";
        var allowed=jdbc.queryForList("select id from members where id=? and " + roles +
                " and status='ACTIVE' and deleted_at is null" + (lock ? " for update" : ""), Long.class, actor);
        if(allowed.isEmpty()) throw error(HttpStatus.FORBIDDEN,"FORBIDDEN","관리자 권한을 확인해 주세요.");
    }
    private static AdminRequestException error(HttpStatus status,String code,String message) { return new AdminRequestException(status,code,message); }
    private static final String INQUIRIES=" from members m cross join lateral jsonb_array_elements(m.inquiries) with ordinality i(payload,position) where m.role='USER' and m.deleted_at is null";
    private static final String APPLICATIONS=" from members m where m.role='USER' and m.deleted_at is null and m.island_resident_application is not null and m.island_resident_application->>'applicationId' is not null";
    private static final String MEMBER="jsonb_build_object('memberId',m.id,'memberName',m.name,'loginId',m.login_id)";
    public AdminPage<JsonNode> list(long actor,boolean resident,String status,int page,int size) {
        return search(actor,resident,status,null,null,null,page,size);
    }

    public AdminPage<JsonNode> residentApplications(long actor,String status,String keyword,int page,int size) {
        return search(actor,true,status,null,keyword,null,page,size);
    }

    private static final String RESIDENT_PORT = """
            (select p.name from ports p where p.id=(m.island_resident_application->>'portId')::bigint)
            """;

    // 문의 검색은 전체 데이터에서 적용하고 페이지를 나눈다.
    public AdminPage<JsonNode> inquiries(long actor,String status,String category,String keyword,Long memberId,int page,int size) {
        return search(actor,false,status,category,keyword,memberId,page,size);
    }

    public List<String> inquiryCategories(long actor) {
        authorize(actor,false,true);
        return jdbc.queryForList("select distinct i.payload->>'category'" + INQUIRIES
                + " and nullif(i.payload->>'category','') is not null order by 1",String.class);
    }

    private AdminPage<JsonNode> search(long actor,boolean resident,String status,String category,String keyword,
                                       Long memberId,int page,int size) {
        authorize(actor,false,!resident);
        if(page<0 || size<1 || size>100) throw error(HttpStatus.BAD_REQUEST,"INVALID_PAGE","페이지 범위를 확인해 주세요.");
        if(status!=null && !(resident ? Set.of("PENDING","APPROVED","REJECTED") : Set.of("RECEIVED","ANSWERED")).contains(status))
            throw error(HttpStatus.BAD_REQUEST,"INVALID_STATUS","상태를 확인해 주세요.");
        String payload=resident ? "m.island_resident_application" : "i.payload";
        String from=(resident ? APPLICATIONS : INQUIRIES)+(status==null ? "" : " and "+payload+"->>'status'=?");
        var args=new ArrayList<Object>(); if(status!=null) args.add(status);
        if(category!=null && !category.isBlank()) {
            from+=" and i.payload->>'category'=?";
            args.add(category.strip());
        }
        if(keyword!=null && !keyword.isBlank()) {
            // 부분 문자열을 검색하며 입력값의 LIKE 특수문자는 그대로 취급한다.
            if(resident) {
                from+=" and (strpos(lower(m.name),lower(?))>0 or strpos(lower(m.login_id),lower(?))>0"
                        +" or strpos(lower(coalesce("+RESIDENT_PORT+",'')),lower(?))>0)";
                for(int i=0;i<3;i++) args.add(keyword.strip());
            } else {
                from+=" and strpos(lower(i.payload->>'title'),lower(?))>0";
                args.add(keyword.strip());
            }
        }
        if(memberId!=null) {
            from+=" and m.id=?";
            args.add(memberId);
        }
        long count=jdbc.queryForObject("select count(*)"+from,Long.class,args.toArray());
        args.add(size); args.add((long)page*size);
        String extra=resident ? " || jsonb_build_object('portName',"+RESIDENT_PORT+")" : "";
        var rows=jdbc.query("select cast("+MEMBER+" || "+payload+extra+" as text)"+from+" order by "+payload+"->>'"+(resident ? "submittedAt" : "createdAt")+"' desc,m.id desc"+(resident ? "" : ",i.position desc")+" limit ? offset ?",(rs,n)->json.readTree(rs.getString(1)),args.toArray());
        return new AdminPage<>(rows,page,size,count,(int)((count+size-1)/size));
    }
    public JsonNode detail(long actor,boolean resident,UUID id) { authorize(actor,false,!resident); return find(resident,id,false); }
    private JsonNode find(boolean resident,UUID id,boolean lock) {
        String payload=resident ? "m.island_resident_application" : "i.payload";
        String extra=resident ? " || jsonb_build_object('eligibility',m.island_resident_verification,'evidenceAvailable',m.island_resident_evidence is not null,'portName',"+RESIDENT_PORT+")" : "";
        var rows=jdbc.query("select cast("+MEMBER+" || "+payload+extra+" as text)"+(resident ? APPLICATIONS : INQUIRIES)+" and "+payload+"->>'"+(resident ? "applicationId" : "id")+"'=?"+(lock ? " for update of m" : ""),(rs,n)->json.readTree(rs.getString(1)),id.toString());
        if(rows.isEmpty()) throw error(HttpStatus.NOT_FOUND,resident ? "RESIDENT_APPLICATION_NOT_FOUND" : "INQUIRY_NOT_FOUND","대상을 찾을 수 없습니다.");
        return rows.getFirst();
    }
    @Transactional(isolation = org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    public JsonNode answer(long actor,UUID id,String content) {
        authorize(actor,true,true);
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

    // 기존 답변 시각과 알림은 유지하고 수정 시각과 변경 이력을 남긴다.
    @Transactional(isolation = org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    public JsonNode editAnswer(long actor, UUID id, String content) {
        authorize(actor,true,true);
        if(content==null || content.isBlank() || content.length()>5000)
            throw error(HttpStatus.BAD_REQUEST,"INVALID_ANSWER","답변은 1~5000자입니다.");
        var row=find(false,id,true);
        if(!"ANSWERED".equals(row.path("status").asText()))
            throw error(HttpStatus.CONFLICT,"INQUIRY_NOT_ANSWERED","답변된 문의만 수정할 수 있습니다.");
        var old=row.path("answer");
        if(content.strip().equals(old.path("content").asText())) return row;
        var updated=json.readTree(old.toString()).deepCopy();
        if(!(updated instanceof tools.jackson.databind.node.ObjectNode answer))
            throw error(HttpStatus.CONFLICT,"INVALID_ANSWER","기존 답변을 확인해 주세요.");
        answer.put("content",content.strip()).put("updatedAt",Instant.now().toString());
        long member=row.path("memberId").asLong();
        var history=json.createObjectNode().put("actorId",actor).put("editedAt",Instant.now().toString());
        history.set("before",old);
        history.set("after",answer);
        jdbc.update("""
            update members m set inquiries=(select jsonb_agg(case when v->>'id'=? then
                jsonb_set(v,'{answer}',?::jsonb) || jsonb_build_object('answerHistory',
                    coalesce(v->'answerHistory','[]'::jsonb) || jsonb_build_array(?::jsonb))
                else v end order by ord)
                from jsonb_array_elements(m.inquiries) with ordinality a(v,ord)),
                updated_at=clock_timestamp() where id=?
            """,id.toString(),answer.toString(),history.toString(),member);
        return find(false,id,false);
    }

    public record EvidenceFile(byte[] content, String contentType) {}

    // 신청 ID로만 증빙을 찾아 최고관리자에게 열람을 허용하고 열람 사실을 기록한다.
    @Transactional
    public EvidenceFile evidence(long actor, UUID id) {
        authorize(actor,true);
        var row=find(true,id,true);
        if(!row.path("evidenceAvailable").asBoolean())
            throw error(HttpStatus.NOT_FOUND,"RESIDENT_EVIDENCE_NOT_FOUND","증빙이 없습니다.");
        long member=row.path("memberId").asLong();
        byte[] encrypted=jdbc.queryForObject("select island_resident_evidence from members where id=?",byte[].class,member);
        String type=row.path("evidenceContentType").asText();
        if(!Set.of("application/pdf","image/png","image/jpeg").contains(type))
            throw error(HttpStatus.CONFLICT,"INVALID_RESIDENT_EVIDENCE","증빙 형식을 확인해 주세요.");
        byte[] content=evidence.decrypt(member,id,encrypted);
        // 권한 변경 전용 감사 테이블의 제약을 유지하며 신청 JSON에 열람 이력을 남긴다.
        jdbc.update("""
            update members set island_resident_application=island_resident_application ||
              jsonb_build_object('evidenceAccessHistory',
                coalesce(island_resident_application->'evidenceAccessHistory','[]'::jsonb)
                || jsonb_build_array(jsonb_build_object('actorId',?::bigint,'viewedAt',clock_timestamp())))
            where id=?
            """,actor,member);
        return new EvidenceFile(content,type);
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
