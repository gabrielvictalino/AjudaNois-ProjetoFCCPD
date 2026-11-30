package login;

import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

public class Senha {
    private static final int ITERACOES = 600000;
    private static final SecureRandom ALEATORIO = new SecureRandom();

    public static String criar(String senha) throws Exception {
        byte[] salt = new byte[16];
        ALEATORIO.nextBytes(salt);
        Base64.Encoder encoder = Base64.getEncoder().withoutPadding();
        return "pbkdf2-sha256$" + ITERACOES + "$" + encoder.encodeToString(salt)
            + "$" + encoder.encodeToString(calcular(senha, salt));
    }

    public static boolean confere(String senha, String armazenada) throws Exception {
        if (armazenada == null) {
            return false;
        }
        String[] partes = armazenada.split("\\$", -1);
        if (partes.length != 4 || !partes[0].equals("pbkdf2-sha256")
                || !partes[1].equals(Integer.toString(ITERACOES))) {
            return false;
        }
        byte[] salt;
        byte[] hash;
        try {
            salt = Base64.getDecoder().decode(partes[2]);
            hash = Base64.getDecoder().decode(partes[3]);
        } catch (IllegalArgumentException erro) {
            return false;
        }
        return salt.length == 16 && hash.length == 32
            && MessageDigest.isEqual(hash, calcular(senha, salt));
    }

    private static byte[] calcular(String senha, byte[] salt) throws Exception {
        PBEKeySpec chave = new PBEKeySpec(senha.toCharArray(), salt, ITERACOES, 256);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(chave).getEncoded();
        } finally {
            chave.clearPassword();
        }
    }
}
