-- ---------------------------------------------------------------------
-- 1. CÓPIAS
-- Só mudam quando chega um evento do serviço dono (nunca por conta própria).
-- ---------------------------------------------------------------------

-- Dono: MS1 (professor.criado / professor.atualizado / professor.removido).
-- Remoção é lógica (ativo = FALSE): a sala continua apontando para o professor.
CREATE TABLE IF NOT EXISTS professores (
    id    INT          PRIMARY KEY,
    nome  VARCHAR(150) NOT NULL,
    ativo BOOLEAN      NOT NULL DEFAULT TRUE
);

-- Dono: MS1 (aluno.criado / aluno.atualizado / aluno.removido).
-- Serve para o professor escolher os alunos que entram na sala quando ela é criada.
CREATE TABLE IF NOT EXISTS alunos (
    id    INT          PRIMARY KEY,
    nome  VARCHAR(150) NOT NULL,
    ativo BOOLEAN      NOT NULL DEFAULT TRUE
);

-- Dono: MS3 (processo_seletivo.publicado / processo_seletivo.encerrado).
-- Serve para impedir a remoção de uma sala que tem processo seletivo aberto.
-- ENCERRADO é definitivo: um evento atrasado "publicado" não reabre o processo.
CREATE TABLE IF NOT EXISTS processos_seletivos (
    id      INT         PRIMARY KEY,
    sala_id INT         NOT NULL,
    status  VARCHAR(20) NOT NULL DEFAULT 'ABERTO',
    CONSTRAINT ck_ps_status CHECK (status IN ('ABERTO', 'ENCERRADO')),
    INDEX idx_ps_sala_status (sala_id, status)
);

-- ---------------------------------------------------------------------
-- 2. DONO
-- Só o MS2 cria e altera estas tabelas. Mudou? Publica evento (sala.*).
-- ---------------------------------------------------------------------

-- `versao` é o controle de concorrência otimista: toda alteração exige a
-- versão que o professor leu, e quem chega depois com a versão velha é rejeitado.
CREATE TABLE IF NOT EXISTS salas (
    id           INT AUTO_INCREMENT PRIMARY KEY,
    nome         VARCHAR(150) NOT NULL,
    professor_id INT          NOT NULL,
    versao       INT          NOT NULL DEFAULT 1,
    CONSTRAINT uk_salas_professor_nome UNIQUE (professor_id, nome),
    CONSTRAINT fk_salas_professor FOREIGN KEY (professor_id) REFERENCES professores (id)
);

-- Alunos que estão na sala. São gravados junto com a sala, na mesma transação,
-- e cada um gera um evento matricula.criada para os outros serviços.
CREATE TABLE IF NOT EXISTS matriculas (
    sala_id  INT NOT NULL,
    aluno_id INT NOT NULL,
    PRIMARY KEY (sala_id, aluno_id),
    INDEX idx_matriculas_aluno (aluno_id),
    CONSTRAINT fk_matriculas_sala  FOREIGN KEY (sala_id)  REFERENCES salas (id) ON DELETE CASCADE,
    CONSTRAINT fk_matriculas_aluno FOREIGN KEY (aluno_id) REFERENCES alunos (id)
);

-- ---------------------------------------------------------------------
-- 3. MENSAGERIA
-- ---------------------------------------------------------------------

-- Saída: o evento é gravado aqui na MESMA transação da alteração do dado.
CREATE TABLE IF NOT EXISTS eventos_outbox (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    exchange_name VARCHAR(120) NOT NULL,
    routing_key VARCHAR(120) NOT NULL,
    payload TEXT NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'PENDENTE',
    tentativas INT NOT NULL DEFAULT 0,
    ultimo_erro VARCHAR(500),
    criado_em TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    publicado_em TIMESTAMP NULL,
    INDEX idx_outbox_pendentes (status, id)
);

-- Entrada: guarda o messageId de cada evento já aplicado, na MESMA transação
-- que atualiza a cópia. Se o RabbitMQ reentregar, o duplicado é ignorado.
CREATE TABLE IF NOT EXISTS eventos_recebidos (
    message_id  VARCHAR(191) COLLATE utf8mb4_bin PRIMARY KEY,
    routing_key VARCHAR(120) NOT NULL,
    recebido_em TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);
