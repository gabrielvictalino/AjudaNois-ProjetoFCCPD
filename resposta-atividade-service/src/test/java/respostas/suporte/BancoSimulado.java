package respostas.suporte;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.Map;
import org.mockito.MockedStatic;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

public class BancoSimulado implements AutoCloseable {
    public final Connection conexao = mock(Connection.class);
    private final MockedStatic<DriverManager> driver = mockStatic(DriverManager.class);
    private final Map<String, PreparedStatement> comandos = new LinkedHashMap<>();

    public BancoSimulado() throws SQLException {
        driver.when(() -> DriverManager.getConnection(anyString(), anyString(), anyString()))
            .thenReturn(conexao);
        when(conexao.prepareStatement(anyString())).thenAnswer(chamada -> {
            String sql = chamada.getArgument(0);
            return comandos.entrySet().stream()
                .filter(item -> sql.contains(item.getKey()))
                .map(Map.Entry::getValue)
                .findFirst()
                .orElseThrow(() -> new AssertionError("Comando não previsto pelo teste: " + sql));
        });
    }

    public PreparedStatement preparar(String trecho) {
        PreparedStatement comando = mock(PreparedStatement.class);
        comandos.put(trecho, comando);
        return comando;
    }

    public ResultSet consultar(String trecho) throws SQLException {
        ResultSet resultado = mock(ResultSet.class);
        when(preparar(trecho).executeQuery()).thenReturn(resultado);
        return resultado;
    }

    @Override
    public void close() {
        driver.close();
    }
}
