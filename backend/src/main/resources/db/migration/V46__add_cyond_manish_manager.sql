INSERT INTO employees (
    employee_code, full_name, email, password, role_type, department, designation,
    joining_date, base_salary, active, company_id, gender, lifecycle_status, site_visitor,
    password_change_required, profile_completed
)
SELECT
    'CY-HO-002',
    'Manish',
    'manish@cyond.com',
    '$2a$10$N.zmdr9k7uOCQb376NoUnuTJ8iAt6Z5EHsM8lE9lBOsl7iAt6Z5EH',
    'MANAGER',
    'Operations',
    'Head of Operations',
    DATE '2026-11-19',
    0,
    TRUE,
    companies.id,
    'PREFER_NOT_TO_SAY',
    'ACTIVE',
    FALSE,
    FALSE,
    FALSE
FROM companies
WHERE companies.code = 'CYOND'
  AND NOT EXISTS (
      SELECT 1 FROM employees
      WHERE employee_code = 'CY-HO-002'
         OR lower(email) = 'manish@cyond.com'
  );
