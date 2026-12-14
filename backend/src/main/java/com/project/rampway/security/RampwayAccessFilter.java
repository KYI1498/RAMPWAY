package com.project.rampway.security;

import com.project.rampway.member.domain.MemberStatus;
import com.project.rampway.member.repository.RampwayMemberRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

/** Bearer JWT를 검증하고 활성 회원의 현재 역할로 인증을 설정합니다. */
class RampwayAccessFilter extends OncePerRequestFilter {

    private final RampwayAccessTokens tokens;
    private final RampwayMemberRepository members;

    RampwayAccessFilter(RampwayAccessTokens tokens, RampwayMemberRepository members) {
        this.tokens = tokens;
        this.members = members;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String header = request.getHeader("Authorization");
        if (header != null && header.regionMatches(true, 0, "Bearer ", 0, 7)) {
            tokens.identity(header.substring(7))
                    .flatMap(identity -> members.findById(identity.memberId())
                            .filter(member -> member.getTokenVersion() == identity.version()))
                    .filter(member -> member.getStatus() == MemberStatus.ACTIVE && member.getRole() != null)
                    .ifPresent(member -> {
                        var authority = new SimpleGrantedAuthority("ROLE_" + member.getRole().name());
                        var authentication = UsernamePasswordAuthenticationToken.authenticated(
                                member.getId().toString(), null, List.of(authority));
                        var context = SecurityContextHolder.createEmptyContext();
                        context.setAuthentication(authentication);
                        SecurityContextHolder.setContext(context);
                    });
        }
        chain.doFilter(request, response);
    }
}
