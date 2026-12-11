-- 1. A plain role (not superuser, so RLS applies to it)
CREATE ROLE rag_app NOLOGIN;
GRANT SELECT ON chunks, documents TO rag_app;

-- 2. Turn RLS on for chunks
ALTER TABLE chunks ENABLE ROW LEVEL SECURITY;

-- 3. The policy
CREATE POLICY chunk_access ON chunks
    FOR SELECT TO rag_app
                   USING (
                   clearance_level = 0
                   OR (
                   department = ANY (string_to_array(current_setting('app.departments', true), ','))
                   AND clearance_level <= NULLIF(current_setting('app.clearance', true), '')::smallint
                   )
                   );