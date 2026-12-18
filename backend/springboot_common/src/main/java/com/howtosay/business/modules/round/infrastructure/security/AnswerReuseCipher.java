package com.howtosay.business.modules.round.infrastructure.security;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class AnswerReuseCipher {
    private static final int NONCE_SIZE = 12;
    private final SecureRandom random = new SecureRandom();
    private final SecretKeySpec key;

    public record Scope(String roomId, String userId, long membershipEpoch, String sourceRoundId) {}

    public AnswerReuseCipher(@Value("${ANSWER_REUSE_KEY}") String key) {
        this.key = new SecretKeySpec(Base64.getDecoder().decode(key), "AES");
    }

    public byte[] encrypt(Scope scope, byte[] data) {
        byte[] nonce = new byte[NONCE_SIZE];
        random.nextBytes(nonce);
        byte[] sealed = transform(Cipher.ENCRYPT_MODE, scope, nonce, data, 0);
        return ByteBuffer.allocate(NONCE_SIZE + sealed.length).put(nonce).put(sealed).array();
    }

    public byte[] decrypt(Scope scope, byte[] sealed) {
        if (sealed.length < NONCE_SIZE + 16) throw new IllegalStateException("invalid ciphertext");
        return transform(Cipher.DECRYPT_MODE, scope, java.util.Arrays.copyOf(sealed, NONCE_SIZE), sealed, NONCE_SIZE);
    }

    private byte[] transform(int mode, Scope scope, byte[] nonce, byte[] data, int offset) {
        try {
            return cipher(mode, scope, nonce).doFinal(data, offset, data.length - offset);
        } catch (GeneralSecurityException ex) {
            // Runtime failure rolls back the receipt and anonymous answer with the private copy.
            throw new IllegalStateException("answer reuse encryption failed", ex);
        }
    }

    private Cipher cipher(int mode, Scope scope, byte[] nonce) throws GeneralSecurityException {
        var cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode, key, new GCMParameterSpec(128, nonce));
        for (String field : new String[]{scope.roomId(), scope.userId(), scope.sourceRoundId()}) {
            byte[] bytes = field.getBytes(StandardCharsets.UTF_8);
            cipher.updateAAD(ByteBuffer.allocate(4).putInt(bytes.length).array());
            cipher.updateAAD(bytes);
        }
        cipher.updateAAD(ByteBuffer.allocate(8).putLong(scope.membershipEpoch()).array());
        return cipher;
    }
}
