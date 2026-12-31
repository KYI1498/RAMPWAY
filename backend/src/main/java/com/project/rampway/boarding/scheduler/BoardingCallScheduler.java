package com.project.rampway.boarding.scheduler;

import com.project.rampway.boarding.service.BoardingCallService;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class BoardingCallScheduler {
    private final BoardingCallService calls;

    public BoardingCallScheduler(BoardingCallService calls) {
        this.calls = calls;
    }

    @Scheduled(fixedDelay = 1000)
    public void tick() {
        calls.tick();
    }
}
