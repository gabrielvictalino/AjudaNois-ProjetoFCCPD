import monitor.RegraCorrecao;
import java.math.BigDecimal;

public class TesteRegraCorrecao {
    private static void igual(Object esperado,Object obtido) {
        if(!esperado.equals(obtido))throw new AssertionError("Esperado: "+esperado+"; obtido: "+obtido);
    }
    public static void main(String[] args) {
        igual(true,RegraCorrecao.coincide(" A ","a"));
        igual(false,RegraCorrecao.coincide("A","B"));
        igual(false,RegraCorrecao.coincide("A",null));
        BigDecimal total=new BigDecimal("4.00");
        igual(new BigDecimal("4.00"),RegraCorrecao.pontos(total,1));
        igual(new BigDecimal("3.00"),RegraCorrecao.pontos(total,2));
        igual(new BigDecimal("2.00"),RegraCorrecao.pontos(total,3));
        igual(new BigDecimal("0.00"),RegraCorrecao.pontos(total,4));
        igual(new BigDecimal("0.00"),RegraCorrecao.pontos(total,null));
        igual(new BigDecimal("0.01"),RegraCorrecao.pontos(new BigDecimal("0.01"),3));
        System.out.println("9 verificações da regra de correção passaram.");
    }
}
