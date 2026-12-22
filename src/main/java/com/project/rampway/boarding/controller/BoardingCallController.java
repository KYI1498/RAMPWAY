package com.project.rampway.boarding.controller;

import com.project.rampway.boarding.service.BoardingCallService;
import com.project.rampway.boarding.dto.BoardingCallDto.*;
import jakarta.validation.Valid;

import com.project.rampway.common.web.AdminEndpoint;
import java.security.Principal;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;

// 승하선 호출과 관련된 관리자 요청 경로를 한 컨트롤러에서 관리한다.
@AdminEndpoint
@RestController
@ConditionalOnProperty(name = "rampway.boarding.enabled", havingValue = "true")
@RequestMapping("/api/admin")
public class BoardingCallController {
    private final BoardingCallService calls;
    public BoardingCallController(BoardingCallService calls) { this.calls = calls; }

    @GetMapping("/boarding-stops")
    // 로그인 사용자 ID를 서비스에 전달해 담당 기항지를 조회한다.
    public Object stops(Principal actor) {
        return calls.boardingStops(Long.parseLong(actor.getName()));
    }

    @GetMapping("/voyage-stops/{stop}/boarding-calls")
    // 호출 목록을 조회한다. 상태 변경은 서비스의 트랜잭션에서만 수행한다.
    public Object list(@PathVariable long stop, @RequestParam(required=false) String view, Principal actor) {
        long member=Long.parseLong(actor.getName());
        return "STATUS".equals(view) ? calls.status(member,stop) : calls.list(member,stop);
    }

    @GetMapping("/boarding-notifications")
    // 현재 관리자에게 전달된 미확인 승선 지연·재계산 결과를 조회한다.
    public ResponseEntity<?> notifications(Principal actor) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(calls.notifications(Long.parseLong(actor.getName())));
    }

    @PostMapping("/voyage-stops/{stop}/boarding-calls")
    // 선행 조건을 검사한 뒤 승인 배치의 첫 미처리 차량 호출을 요청한다.
    public Object start(@PathVariable long stop, Principal actor) {
        long id = Long.parseLong(actor.getName());
        calls.start(id, stop);
        return calls.list(id, stop);
    }

    @PostMapping("/voyage-stops/{stop}/boarding-calls/{id}/board")
    // 현장 관리자의 차량 현장 확인을 처리한다. 선적 완료로 취급하지 않는다.
    public Object board(@PathVariable long stop, @PathVariable long id, Principal actor) {
        long member = Long.parseLong(actor.getName());
        calls.fieldDecision(member, stop, id, false);
        return calls.list(member, stop);
    }

    @PostMapping("/voyage-stops/{stop}/boarding-calls/{id}/no-show")
    // 현장 관리자가 노쇼를 확정하고 재배치를 요청하는 진입점이다.
    public Object noShow(@PathVariable long stop, @PathVariable long id, Principal actor) {
        long member = Long.parseLong(actor.getName());
        calls.fieldDecision(member, stop, id, true);
        return calls.list(member, stop);
    }

    @PostMapping("/voyage-stops/{stop}/boarding-calls/{id}/recall")
    // 기존 호출을 새 안내 회차로 다시 시작한다.
    public Object recall(@PathVariable long stop, @PathVariable long id, Principal actor) {
        long member = Long.parseLong(actor.getName());
        calls.action(member, stop, id, false);
        return calls.list(member, stop);
    }

    @PostMapping("/voyage-stops/{stop}/boarding-calls/{id}/skip")
    // 명세의 건너뛰기는 호출 보류다. 노쇼 확정과 구분하고 미처리 차량은 출항 전에 다시 처리해야 한다.
    public Object skip(@PathVariable long stop, @PathVariable long id, Principal actor) {
        long member = Long.parseLong(actor.getName());
        calls.action(member, stop, id, true);
        return calls.list(member, stop);
    }


    @PostMapping("/voyage-stops/{stop}/entry/close")
    // 신규 입장을 마감한다. 실제 배치 추천과 확정에 앞서 수행하는 단계다.
    public Object closeEntry(@PathVariable long stop,Principal actor) {
        long member=Long.parseLong(actor.getName());
        calls.closeEntry(member,stop);
        return calls.list(member,stop);
    }

    @PutMapping("/voyage-stops/{stop}/ramp")
    // 선박 관리자의 램프 개방·폐쇄 완료 확인을 받는다.
    public Object ramp(@PathVariable long stop,@Valid @RequestBody RampConfirmation body,Principal actor) {
        long member=Long.parseLong(actor.getName());
        calls.ramp(member,stop,body.open());
        return calls.list(member,stop);
    }

    @PostMapping("/voyage-stops/{stop}/boarding-calls/{id}/recognition")
    // 인식 로그 ID를 받아 현재 호출 차량과 일치하는지 확인한다.
    public Object recognition(@PathVariable long stop,@PathVariable long id,@Valid @RequestBody Recognition body,Principal actor) {
        long member=Long.parseLong(actor.getName());
        calls.recognize(member,stop,id,body.plateLogId());
        return calls.list(member,stop);
    }

    @PostMapping("/voyage-stops/{stop}/boarding-calls/{id}/park")
    // 지정 위치 주차 완료를 받아 실제 선적과 다음 순서 호출을 진행한다.
    public Object park(@PathVariable long stop,@PathVariable long id,Principal actor) {
        long member=Long.parseLong(actor.getName());
        calls.park(member,stop,id);
        return calls.list(member,stop);
    }

    @PostMapping("/voyage-stops/{stop}/boarding-calls/{id}/playback/claim")
    // 동일 음성이 여러 화면에서 중복 재생되지 않도록 담당 권한을 요청한다.
    public Object claim(@PathVariable long stop,@PathVariable long id,@Valid @RequestBody Playback body,Principal actor) {
        return calls.playback(Long.parseLong(actor.getName()),stop,id,body,false);
    }

    @PostMapping("/voyage-stops/{stop}/boarding-calls/{id}/playback/complete")
    // 담당 화면의 음성 재생 완료를 받아 다음 안내 시각을 조정한다.
    public Object complete(@PathVariable long stop,@PathVariable long id,@Valid @RequestBody Playback body,Principal actor) {
        return calls.playback(Long.parseLong(actor.getName()),stop,id,body,true);
    }

    @PostMapping("/voyage-stops/{stop}/unloading-confirmations")
    // 차량 ID와 하선 인식 로그로 실제 하선을 확인한다.
    public Object unload(@PathVariable long stop,@Valid @RequestBody UnloadingConfirmation body,Principal actor) {
        return calls.unload(Long.parseLong(actor.getName()),stop,body.vehicleId(),body.plateLogId());
    }

    @PostMapping("/voyage-stops/{stop}/boarding-replans/retry")
    // 노쇼 재계산 실패 또는 중단 시 기존 작업 흐름을 다시 시작한다.
    public Object retry(@PathVariable long stop,Principal actor) {
        long member=Long.parseLong(actor.getName());
        calls.retryReplan(member,stop);
        return calls.list(member,stop);
    }
}
