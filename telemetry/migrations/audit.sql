-- Read-only after migration. Matching legacy values can be legitimate.
SELECT session_id, ts, pid, kind, value, COUNT(*) AS copies
FROM readings WHERE event_id IS NULL
GROUP BY session_id, ts, pid, kind, value HAVING COUNT(*) > 1;
-- Expect zero mismatches, including obsolete groups.
WITH actual AS (
  SELECT COALESCE(NULLIF(kind,''),'legacy') kind, pid, COALESCE(label,'') label, COUNT(*) n
  FROM readings GROUP BY 1,2,3
)
SELECT * FROM (SELECT * FROM actual EXCEPT SELECT kind,pid,label,n FROM reading_counts)
UNION ALL SELECT * FROM (SELECT kind,pid,label,n FROM reading_counts EXCEPT SELECT * FROM actual);
