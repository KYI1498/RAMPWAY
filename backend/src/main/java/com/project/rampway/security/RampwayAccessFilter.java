package com.project.rampway.security;

<<<<<<< HEAD
import com.project.rampway.members.repository.MemberRepository;

=======
import com.project.rampway.member.domain.MemberStatus;
import com.project.rampway.member.repository.RampwayMemberRepository;
>>>>>>> 3842aa219ed8a72ca20441f974a7eb760382ed02
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
<<<<<<< HEAD

=======
>>>>>>> 3842aa219ed8a72ca20441f974a7eb760382ed02
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

<<<<<<< HEAD
// Bearer 토큰과 DB 세션을 검증하고 활성 계정의 현재 역할로 요청을 인증한다.
class RampwayAccessFilter extends OncePerRequestFilter {

    private final RampwayAccessTokens tokens;
    private final MemberRepository members;
    private final com.project.rampway.auth.admin.service.LoginSessionService sessions;

    RampwayAccessFilter(
            RampwayAccessTokens tokens,
            MemberRepository members,
            com.project.rampway.auth.admin.service.LoginSessionService sessions) {
        this.tokens = tokens;
        this.members = members;
        this.sessions = sessions;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain chain)
=======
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
>>>>>>> 3842aa219ed8a72ca20441f974a7eb760382ed02
            throws ServletException, IOException {
        String header = request.getHeader("Authorization");
        if (header != null && header.regionMatches(true, 0, "Bearer ", 0, 7)) {
            tokens.identity(header.substring(7))
<<<<<<< HEAD
                    .flatMap(
                            identity ->
                                    members.findById(identity.memberId())
                                            .filter(
                                                    member ->
                                                            sessions.active(
                                                                    member.getId(),
                                                                    header.substring(7))))
                    .filter(
                            member ->
                                    "ACTIVE".equals(member.getStatus()) && member.getRole() != null)
                    .ifPresent(
                            member -> {
                                var authority =
                                        new SimpleGrantedAuthority(
                                                "ROLE_" + member.getRole().name());
                                var authentication =
                                        UsernamePasswordAuthenticationToken.authenticated(
                                                member.getId().toString(),
                                                null,
                                                List.of(authority));
                                var context = SecurityContextHolder.createEmptyContext();
                                context.setAuthentication(authentication);
                                SecurityContextHolder.setContext(context);
                            });
=======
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
>>>>>>> 3842aa219ed8a72ca20441f974a7eb760382ed02
        }
        chain.doFilter(request, response);
    }
}
