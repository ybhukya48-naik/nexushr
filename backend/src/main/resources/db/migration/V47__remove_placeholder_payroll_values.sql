UPDATE employees
SET annual_ctc = NULL
WHERE annual_ctc = 700000;

DELETE FROM payroll_records
WHERE status = 'GENERATED'
  AND (ctc = 700000 OR (COALESCE(ctc, 0) = 0 AND COALESCE(gross_salary, 0) = 0 AND COALESCE(net_salary, 0) = 0));
