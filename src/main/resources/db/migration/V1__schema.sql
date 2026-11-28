CREATE EXTENSION IF NOT EXISTS vector;

CREATE TABLE documents (
    doc_id      text PRIMARY KEY,
    path        text NOT NULL,
    title       text NOT NULL,
    sha256      text NOT NULL,
    code        text,
    version     text,
    valid_from  date,
    valid_to    date,
    replaces    text,
    owner       text,
    updated_on  date,
    superseded  boolean NOT NULL DEFAULT false,
    status      text NOT NULL CHECK (status IN ('current', 'obsolete')),
    ingested_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE chunks (
    chunk_id     text PRIMARY KEY,
    doc_id       text NOT NULL REFERENCES documents (doc_id) ON DELETE CASCADE,
    chunk_index  integer NOT NULL,
    section_path text NOT NULL,
    page         integer,
    text         text NOT NULL,
    tsv          tsvector GENERATED ALWAYS AS (to_tsvector('spanish', text)) STORED
);
CREATE INDEX chunks_doc_id_idx ON chunks (doc_id);
CREATE INDEX chunks_tsv_idx ON chunks USING gin (tsv);

-- Un perfil = proveedor + modelo + dimensión de embeddings.
CREATE TABLE embedding_profiles (
    profile_id  text PRIMARY KEY,
    provider    text NOT NULL,
    model       text NOT NULL,
    dimension   integer NOT NULL CHECK (dimension BETWEEN 8 AND 4096),
    created_at  timestamptz NOT NULL DEFAULT now()
);

-- Vectores por perfil: cambiar de modelo no borra los anteriores.
CREATE TABLE chunk_embeddings (
    chunk_id    text NOT NULL REFERENCES chunks (chunk_id) ON DELETE CASCADE,
    profile_id  text NOT NULL REFERENCES embedding_profiles (profile_id),
    embedding   vector NOT NULL,
    PRIMARY KEY (chunk_id, profile_id)
);
