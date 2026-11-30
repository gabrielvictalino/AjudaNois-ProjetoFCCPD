-- Executar UMA vez, após o esquema original (em banco novo: Docker executa em ordem).
-- Em banco com histórico, revisar o estado das atividades antigas antes de usar.
ALTER TABLE alunos ADD COLUMN ativo BOOLEAN NOT NULL DEFAULT TRUE;
ALTER TABLE salas ADD COLUMN ativo BOOLEAN NOT NULL DEFAULT TRUE;
ALTER TABLE monitores ADD COLUMN ativo BOOLEAN NOT NULL DEFAULT TRUE;
ALTER TABLE atividades ADD COLUMN status VARCHAR(20) NOT NULL DEFAULT 'ABERTA';
CREATE INDEX idx_outbox_pendentes ON eventos_outbox (status, id);

-- Recebimento persistente: uma resposta por aluno e atividade, antes da correção.
CREATE TABLE IF NOT EXISTS respostas_recebidas (
    resposta_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
    atividade_id INT NOT NULL, aluno_id INT NOT NULL,
    enviada_em TIMESTAMP(3) NOT NULL,
    payload JSON NOT NULL,
    UNIQUE KEY uk_respostas_aluno (atividade_id, aluno_id),
    CONSTRAINT fk_respostas_atividade FOREIGN KEY (atividade_id) REFERENCES atividades (id)
) ENGINE=InnoDB;

-- Deduplicação de entregas RabbitMQ (na mesma transação do processamento).
CREATE TABLE IF NOT EXISTS eventos_recebidos (
    message_id VARCHAR(191) COLLATE utf8mb4_bin PRIMARY KEY,
    recebido_em TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
