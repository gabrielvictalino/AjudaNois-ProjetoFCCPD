package monitor;

import java.math.BigDecimal;
import java.math.RoundingMode;

public final class RegraCorrecao {
    private RegraCorrecao() {}
    public static boolean coincide(String gabarito, String resposta) {
        return resposta != null && gabarito.strip().equalsIgnoreCase(resposta.strip());
    }
    // Adaptação do pódio do código original: multiplicador sobre a soma dos pesos.
    public static BigDecimal pontos(BigDecimal total, Integer posicao) {
        BigDecimal fator = posicao == null ? BigDecimal.ZERO : switch (posicao) {
            case 1 -> BigDecimal.ONE;
            case 2 -> new BigDecimal("0.75");
            case 3 -> new BigDecimal("0.50");
            default -> BigDecimal.ZERO;
        };
        return total.multiply(fator).setScale(2, RoundingMode.HALF_UP);
    }
}
