-- CYOND-specific holidays for calendar year 2027.
-- Christmas is recorded as 25-Dec-2027 because the supplied list is headed 2027
-- but prints 25-Dec-2025 in its final row.
-- Existing global and Gorle Group holidays are deliberately preserved.

INSERT INTO company_holidays (holiday_date, name, company_code)
SELECT v.holiday_date, v.name, 'CYOND'
FROM (
    VALUES
        (DATE '2027-01-01', 'New Year'),
        (DATE '2027-01-15', 'Sankranthi'),
        (DATE '2027-01-26', 'Republic Day'),
        (DATE '2027-03-10', 'Ramzan'),
        (DATE '2027-04-07', 'Ugadi'),
        (DATE '2027-06-07', 'Bakrid'),
        (DATE '2027-08-04', 'Ganesh Chathurthi'),
        (DATE '2027-10-02', 'Gandhi Jayanthi'),
        (DATE '2027-10-29', 'Diwali'),
        (DATE '2027-12-25', 'Christmas')
) AS v(holiday_date, name)
WHERE NOT EXISTS (
    SELECT 1
    FROM company_holidays existing
    WHERE existing.holiday_date = v.holiday_date
      AND UPPER(COALESCE(existing.company_code, '')) = 'CYOND'
);
