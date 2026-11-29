-- Tabelas locais com prefixo para evitar colisões com o MS6 original (DDL não fornecido).
CREATE TABLE IF NOT EXISTS aluno_perfis (id INT PRIMARY KEY, nome VARCHAR(150) NOT NULL, ativo BOOLEAN NOT NULL DEFAULT TRUE);
CREATE TABLE IF NOT EXISTS aluno_salas (id INT PRIMARY KEY, nome VARCHAR(150) NOT NULL, ativo BOOLEAN NOT NULL DEFAULT TRUE);
CREATE TABLE IF NOT EXISTS aluno_matriculas (aluno_id INT NOT NULL, sala_id INT NOT NULL, ativo BOOLEAN NOT NULL, PRIMARY KEY(aluno_id,sala_id));
CREATE TABLE IF NOT EXISTS aluno_atividades (id INT PRIMARY KEY, sala_id INT NOT NULL, monitor_id INT NOT NULL, data_envio VARCHAR(50) NOT NULL, finalizada BOOLEAN NOT NULL DEFAULT FALSE, questoes JSON NOT NULL, INDEX(sala_id));
CREATE TABLE IF NOT EXISTS aluno_encerramentos (atividade_id INT PRIMARY KEY);
CREATE TABLE IF NOT EXISTS aluno_respostas (resposta_id CHAR(36) PRIMARY KEY, atividade_id INT NOT NULL, aluno_id INT NOT NULL, enviada_em VARCHAR(50) NOT NULL, respostas JSON NOT NULL, UNIQUE(atividade_id,aluno_id));
CREATE TABLE IF NOT EXISTS aluno_resultados (resposta_id CHAR(36) PRIMARY KEY, atividade_id INT NOT NULL, aluno_id INT NOT NULL, correta BOOLEAN NOT NULL, posicao INT NULL, pontos DECIMAL(6,2) NOT NULL);
CREATE TABLE IF NOT EXISTS aluno_eventos_recebidos (message_id VARCHAR(191) COLLATE utf8mb4_bin PRIMARY KEY, recebido_em TIMESTAMP DEFAULT CURRENT_TIMESTAMP);
CREATE TABLE IF NOT EXISTS eventos_outbox (id BIGINT AUTO_INCREMENT PRIMARY KEY, exchange_name VARCHAR(120) NOT NULL, routing_key VARCHAR(120) NOT NULL, payload TEXT NOT NULL, status VARCHAR(20) NOT NULL DEFAULT 'PENDENTE', tentativas INT NOT NULL DEFAULT 0, ultimo_erro VARCHAR(500), criado_em TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP, publicado_em TIMESTAMP NULL, INDEX(status,id));
