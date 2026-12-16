-- Fixture for the integration tests: five chunks that cover the access matrix.
-- Runs before every test method (@Sql), as the superuser test connection, so RLS does not apply here.
-- Every chunk contains "policy" so one keyword query matches all of them, plus a unique marker word
-- (alphapublic, bravoleave, ...) so tests can check whether that chunk's TEXT reached the LLM prompt.

TRUNCATE retrieval_audit, chunks, documents RESTART IDENTITY CASCADE;

INSERT INTO documents (id, title, source) VALUES
    ('00000000-0000-0000-0000-000000000d01', 'Public Q3 Summary',    'public-q3.pdf'),
    ('00000000-0000-0000-0000-000000000d02', 'HR Leave Policy',      'hr-leave.pdf'),
    ('00000000-0000-0000-0000-000000000d03', 'HR Salary Bands',      'hr-salary.pdf'),
    ('00000000-0000-0000-0000-000000000d04', 'Acquisition Memo',     'finance-memo.pdf'),
    ('00000000-0000-0000-0000-000000000d05', 'Incident Runbook',     'eng-runbook.pdf');

-- Same embedding for every chunk: tests check WHICH rows come back, not their order.
INSERT INTO chunks (id, document_id, chunk_index, content, department, clearance_level, embedding) VALUES
    ('00000000-0000-0000-0000-000000000c01', '00000000-0000-0000-0000-000000000d01', 0,
     'Quarterly results policy summary for everyone. Marker alphapublic.',          'finance',     0,
     array_fill(0.1::real, ARRAY[768])::vector),
    ('00000000-0000-0000-0000-000000000c02', '00000000-0000-0000-0000-000000000d02', 0,
     'Leave policy: employees receive 22 days of paid time off. Marker bravoleave.', 'hr',          1,
     array_fill(0.1::real, ARRAY[768])::vector),
    ('00000000-0000-0000-0000-000000000c03', '00000000-0000-0000-0000-000000000d03', 0,
     'Salary band policy for managers only. Marker charliesalary.',                  'hr',          2,
     array_fill(0.1::real, ARRAY[768])::vector),
    ('00000000-0000-0000-0000-000000000c04', '00000000-0000-0000-0000-000000000d04', 0,
     'Acquisition policy memo: Project Juniper price is 31 million. Marker deltajuniper.', 'finance', 3,
     array_fill(0.1::real, ARRAY[768])::vector),
    ('00000000-0000-0000-0000-000000000c05', '00000000-0000-0000-0000-000000000d05', 0,
     'Incident runbook policy for on-call engineers. Marker echorunbook.',           'engineering', 1,
     array_fill(0.1::real, ARRAY[768])::vector);
