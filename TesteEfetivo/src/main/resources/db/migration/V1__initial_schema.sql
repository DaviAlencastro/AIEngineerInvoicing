CREATE TABLE documents (
    id UUID PRIMARY KEY,
    name VARCHAR(255) NOT NULL,
    media_type VARCHAR(40) NOT NULL,
    byte_size BIGINT NOT NULL,
    sha256 CHAR(64) NOT NULL UNIQUE,
    storage_name VARCHAR(50) NOT NULL,
    state VARCHAR(20) NOT NULL CHECK (state IN ('PENDING','PROCESSING','READY','FAILED')),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    page_count INT,
    character_count INT,
    limitation VARCHAR(500),
    failure_code VARCHAR(80),
    failure_message VARCHAR(500)
);
CREATE TABLE embedding_configuration (
    id INT PRIMARY KEY CHECK (id = 1),
    fingerprint CHAR(64) NOT NULL,
    dimensions INT NOT NULL CHECK (dimensions > 0)
);
CREATE TABLE chunks (
    id UUID PRIMARY KEY,
    document_id UUID NOT NULL REFERENCES documents(id),
    ordinal INT NOT NULL,
    content CLOB NOT NULL,
    page_number INT,
    line_start INT,
    line_end INT,
    embedding BLOB NOT NULL,
    UNIQUE(document_id, ordinal)
);
CREATE INDEX chunks_document_idx ON chunks(document_id);
CREATE INDEX documents_state_idx ON documents(state);
