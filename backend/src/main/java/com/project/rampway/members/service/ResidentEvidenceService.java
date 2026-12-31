package com.project.rampway.members.service;

import com.project.rampway.common.exception.ApiException;
import com.project.rampway.common.exception.ErrorCode;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

// 증빙은 심사 중인 본인 신청 한 건에만 붙이며, 응답과 로그에는 증빙 본문을 노출하지 않는다.
@Service
public class ResidentEvidenceService {
    private static final int MAX_BYTES = 5 * 1024 * 1024;
    private static final int NONCE_BYTES = 12;
    private final JdbcTemplate jdbc;
    private final SecureRandom random = new SecureRandom();
    private final String encodedKey;

    public ResidentEvidenceService(JdbcTemplate jdbc,
            @Value("${rampway.members.resident-evidence-key:}") String encodedKey) {
        this.jdbc = jdbc;
        this.encodedKey = encodedKey;
    }

    @Transactional
    public void submit(Long memberId, UUID applicationId, MultipartFile evidence) {
        if (evidence.getSize() > MAX_BYTES) throw new ApiException(ErrorCode.FILE_SIZE_EXCEEDED);
        if (evidence.isEmpty()) throw invalidEvidence();
        byte[] document;
        try (var stream = evidence.getInputStream()) {
            document = stream.readNBytes(MAX_BYTES + 1);
        } catch (IOException exception) {
            throw invalidEvidence();
        }
        if (document.length > MAX_BYTES) throw new ApiException(ErrorCode.FILE_SIZE_EXCEEDED);
        String contentType = detectType(document);
        byte[] encrypted = encrypt(memberId, applicationId, document);

        // 상태와 신청 ID를 한 UPDATE에서 확인하므로 동시에 심사가 끝난 신청은 덮어쓸 수 없다.
        int updated = jdbc.update("""
            update members set island_resident_evidence = ?,
                island_resident_application = island_resident_application || jsonb_build_object(
                    'evidenceContentType', ?::text, 'evidenceSubmittedAt', clock_timestamp())
            where id = ? and role = 'USER' and status = 'ACTIVE' and deleted_at is null
              and island_resident_application->>'status' = 'PENDING'
              and island_resident_application->>'applicationId' = ?
            """, encrypted, contentType, memberId, applicationId.toString());
        if (updated == 0) throw new ApiException(ErrorCode.RESIDENT_APPLICATION_NOT_FOUND);
    }

    // 이름과 확장자를 신뢰하지 않고 파일 시그니처만 확인한다. 파일은 공개 경로에 저장하지 않는다.
    private String detectType(byte[] document) {
        String prefix = HexFormat.of().formatHex(document, 0, Math.min(document.length, 8));
        if (prefix.startsWith("255044462d")) return "application/pdf";
        if (prefix.equals("89504e470d0a1a0a")) return "image/png";
        if (prefix.startsWith("ffd8ff")) return "image/jpeg";
        throw invalidEvidence();
    }

    // 심사 권한을 확인한 호출자만 사용한다. 회원·신청 ID가 달라지면 복호화가 실패한다.
    public byte[] decrypt(long memberId, UUID applicationId, byte[] encrypted) {
        try {
            byte[] key = Base64.getDecoder().decode(encodedKey);
            if (key.length != 32 || encrypted == null || encrypted.length < NONCE_BYTES + 16)
                throw new IllegalArgumentException();
            var buffer = ByteBuffer.wrap(encrypted);
            byte[] nonce = new byte[NONCE_BYTES];
            buffer.get(nonce);
            byte[] body = new byte[buffer.remaining()];
            buffer.get(body);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, nonce));
            cipher.updateAAD((memberId + ":" + applicationId).getBytes(StandardCharsets.UTF_8));
            return cipher.doFinal(body);
        } catch (GeneralSecurityException | IllegalArgumentException exception) {
            throw new ApiException(ErrorCode.RESIDENT_EVIDENCE_UNAVAILABLE);
        }
    }

    // nonce 12바이트를 암호문 앞에 붙인다. 회원·신청 ID를 인증 데이터로 묶어 바꿔치기를 검출한다.
    private byte[] encrypt(Long memberId, UUID applicationId, byte[] document) {
        try {
            byte[] key = Base64.getDecoder().decode(encodedKey);
            if (key.length != 32) throw new IllegalArgumentException();
            byte[] nonce = new byte[NONCE_BYTES];
            random.nextBytes(nonce);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, nonce));
            cipher.updateAAD((memberId + ":" + applicationId).getBytes(StandardCharsets.UTF_8));
            byte[] body = cipher.doFinal(document);
            return ByteBuffer.allocate(nonce.length + body.length).put(nonce).put(body).array();
        } catch (GeneralSecurityException | IllegalArgumentException exception) {
            throw new ApiException(ErrorCode.RESIDENT_EVIDENCE_UNAVAILABLE);
        }
    }

    private ApiException invalidEvidence() {
        return new ApiException(ErrorCode.INVALID_RESIDENT_EVIDENCE);
    }
}
