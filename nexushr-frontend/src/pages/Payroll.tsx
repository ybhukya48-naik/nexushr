import { isCompanyMatch } from "../utils/company";
import { getWorkspaceCompany } from "../utils/workspace";
import { useEffect, useMemo, useRef, useState } from "react";
import { useNavigate } from "react-router-dom";
import {
  createPayroll,
  updatePayroll,
  getEmployees,
  getCurrentEmployee,
  getEmployeePayroll,
  getPayrollAutoComponents,
  getPayrollRecords,
  generatePayrollFromAttendance,
  getPayslip,
  downloadPayslipPdf,
  emailPayslip,
  markPayrollPaid,
  type EmployeeResponse,
  type PayrollAutoComponentsResponse,
  type PayrollRecord,
  type PayrollEditRequest,
  type PayslipResponse,
} from "../api";

function money(value: number) {
  return `${String.fromCharCode(0x20B9)}${Number(value || 0).toLocaleString("en-IN", {
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
  })}`;
}

function hoursMinutes(minutes: number) {
  const safe = Math.max(0, Math.round(minutes));
  return `${Math.floor(safe / 60)}h ${safe % 60}m`;
}

function currentMonth() {
  return new Date().toISOString().slice(0, 7);
}

function toOptionalNumber(value: string): number | undefined {
  const trimmed = value.trim();

  if (!trimmed) {
    return undefined;
  }

  return Number(trimmed);
}

export default function Payroll() {
  const navigate = useNavigate();
  const role = (localStorage.getItem("nexushr_role") || "EMPLOYEE").toUpperCase();
  const isManagementRole = ["ADMIN", "SUPER_ADMIN", "HR"].includes(role);
  const isPersonalPayroll = !isManagementRole;

  const [employees, setEmployees] = useState<EmployeeResponse[]>([]);
  const [selectedCompany, setSelectedCompany] = useState<string>(
    () => getWorkspaceCompany() ?? "CYOND",
  );
  useEffect(() => {
    const sync = () => setSelectedCompany(getWorkspaceCompany() ?? "CYOND");
    window.addEventListener("nexushr-company", sync);
    return () => window.removeEventListener("nexushr-company", sync);
  }, []);
  const [records, setRecords] = useState<PayrollRecord[]>([]);
  const [selectedEmployee, setSelectedEmployee] = useState("");
  const [employeeSearch, setEmployeeSearch] = useState("");
  const [payMonth, setPayMonth] = useState(currentMonth());

  const [ctc, setCtc] = useState("");
  const [basicSalary, setBasicSalary] = useState("");
  const [hra, setHra] = useState("");
  const [conveyance, setConveyance] = useState("");
  const [medical, setMedical] = useState("");
  const [otherAllowance, setOtherAllowance] = useState("");
  const [bonus, setBonus] = useState("");
  const [leaveDeduction, setLeaveDeduction] = useState("");
  const [editingRecordId, setEditingRecordId] = useState<number | null>(null);
  const [overtime, setOvertime] = useState("");
  const [pf, setPf] = useState("");
  const [insurance, setInsurance] = useState("");
  const [professionalTax, setProfessionalTax] = useState("");
  const [tds, setTds] = useState("");
  const [otherDeductions, setOtherDeductions] = useState("");
  const [autoFromAttendance, setAutoFromAttendance] = useState(true);

  const [generatingFromHours, setGeneratingFromHours] = useState(false);


  const [autoComponents, setAutoComponents] =
    useState<PayrollAutoComponentsResponse | null>(null);
  const [autoComponentsLoading, setAutoComponentsLoading] = useState(false);
  const autoRequest = useRef(0);

  const [loading, setLoading] = useState(true);
  const [saving, setSaving] = useState(false);
  const [message, setMessage] = useState("");
  const [error, setError] = useState("");

  const [payslip, setPayslip] = useState<PayslipResponse | null>(null);
  const [payslipLoading, setPayslipLoading] = useState(false);
  const [downloadingId, setDownloadingId] = useState<number | null>(null);
  const [emailingId, setEmailingId] = useState<number | null>(null);

  const companyEmployees = useMemo(
    () =>
      employees.filter(
        (employee) =>
          employee.active === true &&
          (selectedCompany === "All Companies" ||
            isCompanyMatch(employee.companyCode, selectedCompany)),
      ),
    [employees, selectedCompany],
  );

  const payrollEmployees = useMemo(
    () => companyEmployees,
    [companyEmployees],
  );

  const selectedEmployeeData = useMemo(
    () =>
      payrollEmployees.find(
        (employee) => String(employee.id) === selectedEmployee,
      ) ?? null,
    [payrollEmployees, selectedEmployee],
  );

  const companyRecords = useMemo(
    () =>
      records.filter(
        (record) =>
          record.payMonth === payMonth &&
          (selectedCompany === "All Companies" ||
            isCompanyMatch(record.employee.companyCode, selectedCompany)),
      ),
    [records, selectedCompany, payMonth],
  );

  const visibleRecords = isManagementRole ? companyRecords : records;

  const [summaryYear, setSummaryYear] = useState(String(new Date().getFullYear()));
  const [summaryCompact, setSummaryCompact] = useState(false);

  const monthlyPayrollSummary = useMemo(() => {
    const companies = [
      { code: "CYOND", name: "CYOND" },
      { code: "GORLE", name: "Gorle Group" },
    ];

    return companies.map((company) => ({
      ...company,
      months: Array.from({ length: 12 }, (_, index) => {
        const monthKey = `${summaryYear}-${String(index + 1).padStart(2, "0")}`;
        const monthRecords = records.filter((record) => {
          const code = (record.employee.companyCode || "").trim().toUpperCase();
          const normalizedCode = code === "GGEA" ? "GORLE" : code;
          return record.payMonth === monthKey && normalizedCode === company.code;
        });

        return {
          month: monthKey,
          label: new Date(`${monthKey}-01T00:00:00`).toLocaleDateString("en-IN", {
            month: "long",
          }),
          employeeCount: new Set(monthRecords.map((record) => record.employee.id)).size,
          gross: monthRecords.reduce((sum, record) => sum + Number(record.grossSalary || 0), 0),
          net: monthRecords.reduce((sum, record) => sum + Number(record.netSalary || 0), 0),
        };
      }),
    }));
  }, [records, summaryYear]);

  async function loadData() {
    setLoading(true);
    setError("");

    try {
      if (!isManagementRole) {
        const me = await getCurrentEmployee();

        setEmployees([me]);
        setSelectedCompany(me.companyCode || "CYOND");
        setSelectedEmployee(String(me.id));

        const payrollData = await getEmployeePayroll(me.id);

        setRecords(payrollData);
        return;
      }

      const [employeeData, payrollData] = await Promise.all([
        getEmployees(),
        getPayrollRecords(),
      ]);

      setEmployees(employeeData);
      setRecords(payrollData);
    } catch (err) {
      console.error("Payroll load failed:", err);

      setError(
        err instanceof Error
          ? err.message
          : "Unable to load payroll data.",
      );
    } finally {
      setLoading(false);
    }
  }

  async function loadAutoComponents(
    employeeId: string,
    targetMonth: string,
  ) {
    const requestId = ++autoRequest.current;
    if (!isManagementRole || !employeeId) {
      setAutoComponents(null);
      setAutoComponentsLoading(false);
      return;
    }

    setAutoComponentsLoading(true);

    try {
      const components = await getPayrollAutoComponents(
        Number(employeeId),
        targetMonth,
      );

      if (requestId !== autoRequest.current) return;
      setAutoComponents(components);

      if (autoFromAttendance) {
        setOvertime("");
      }
    } catch (err) {
      if (requestId !== autoRequest.current) return;
      console.error("Auto payroll component load failed:", err);
      setAutoComponents(null);
      setError(err instanceof Error ? err.message : "Unable to calculate attendance.");
    } finally {
      if (requestId === autoRequest.current) setAutoComponentsLoading(false);
    }
  }

  async function handleGenerateFromHours() {
    setGeneratingFromHours(true);
    setError("");
    setMessage("");
    try {
      const result = await generatePayrollFromAttendance(payMonth, selectedCompany);
      setMessage(result.message);
      await loadData();
      document.getElementById("payroll-records")?.scrollIntoView({ behavior: "smooth", block: "start" });
    } catch (err) {
      setError(err instanceof Error ? err.message : "Unable to generate payroll from working hours.");
    } finally {
      setGeneratingFromHours(false);
    }
  }

  useEffect(() => {
    void loadData();
  }, []);

  useEffect(() => {
    void loadAutoComponents(selectedEmployee, payMonth);
  }, [selectedEmployee, payMonth, isManagementRole, autoFromAttendance]);


  function handleEditPayroll(record: PayrollRecord) {
    if (record.status === "PAID") {
      setError("Paid salary records cannot be edited.");
      return;
    }

    setError("");
    setMessage("");
    setPayslip(null);

    setEditingRecordId(record.id);
    setSelectedEmployee(String(record.employee.id));
    setPayMonth(record.payMonth);
    setAutoFromAttendance(false);

    setBasicSalary(String(record.basicSalary ?? 0));
    setHra(String(record.hra ?? 0));
    setConveyance(String(record.conveyance ?? 0));
    setMedical(String(record.medical ?? 0));
    setOtherAllowance(String(record.others ?? 0));
    setBonus(String(record.bonus ?? 0));

    setPf(String(record.pf ?? 0));
    setInsurance(String(record.esi ?? 0));
    setProfessionalTax(String(record.pt ?? 0));
    setTds(String(record.taxAmount ?? 0));
    setLeaveDeduction(String(record.leaveDeduction ?? 0));
    setOtherDeductions(String(record.otherDeductions ?? 0));

    setCtc("");

    window.setTimeout(() => {
      document.getElementById("payroll-form")?.scrollIntoView({
        behavior: "smooth",
        block: "start",
      });
    }, 0);
  }

  function handleCancelEdit() {
    setEditingRecordId(null);
    setBasicSalary("");
    setHra("");
    setConveyance("");
    setMedical("");
    setOtherAllowance("");
    setLeaveDeduction("");
    setBonus("");
    setPf("");
    setInsurance("");
    setProfessionalTax("");
    setTds("");
    setOtherDeductions("");
    setCtc("");
    setAutoFromAttendance(true);
    setError("");
    setMessage("");
  }
  async function handleGenerate(event: React.FormEvent<HTMLFormElement>) {
    event.preventDefault();

    if (!isManagementRole) {
      setError("Only HR, Admin or Super Admin users can generate payroll.");
      return;
    }

    if (!selectedEmployee) {
      setError("Please select an employee.");
      return;
    }

    setSaving(true);
    setError("");
    setMessage("");

    try {
      let saved: PayrollRecord;

      if (editingRecordId !== null) {
        const editPayload: PayrollEditRequest = {
          basicSalary: Number(basicSalary) || 0,
          hra: Number(hra) || 0,
          conveyance: Number(conveyance) || 0,
          medical: Number(medical) || 0,
          otherAllowance: Number(otherAllowance) || 0,
          bonus: Number(bonus) || 0,
          pf: Number(pf) || 0,
          esi: Number(insurance) || 0,
          pt: Number(professionalTax) || 0,
          tds: Number(tds) || 0,
          leaveDeduction: Number(leaveDeduction) || 0,
          otherDeductions: Number(otherDeductions) || 0,
        };

        saved = await updatePayroll(editingRecordId, editPayload);
      } else {
        saved = await createPayroll({
          employeeId: Number(selectedEmployee),
          payMonth,
          autoFromAttendance,
          ctc: toOptionalNumber(ctc),
          hra: toOptionalNumber(hra),
          bonus: toOptionalNumber(bonus),
          overtime: toOptionalNumber(overtime),
          pf: toOptionalNumber(pf),
          esi: toOptionalNumber(insurance),
          pt: toOptionalNumber(professionalTax),
          tds: toOptionalNumber(tds),
          leaveDeduction: toOptionalNumber(leaveDeduction),
          otherDeductions: toOptionalNumber(otherDeductions),
        });
      }

      setRecords((current) => [
        saved,
        ...current.filter((record) => !(record.employee.id === saved.employee.id && record.payMonth === saved.payMonth)),
      ]);
      setMessage(
        editingRecordId !== null
          ? "Salary record updated successfully. Updated payslip is shown below."
          : "Salary record saved. Payslip generated below."
      );
      setEditingRecordId(null);
      await handlePayslip(saved.id);

      setCtc("");
      setBasicSalary("");
      setConveyance("");
      setMedical("");
      setOtherAllowance("");
      setLeaveDeduction("");
      setHra("");
      setBonus("");
      setOvertime("");
      setPf("");
      setInsurance("");
      setProfessionalTax("");
      setTds("");
      setOtherDeductions("");

      await loadData();
      window.setTimeout(() => {
        document.getElementById("payslip-preview")?.scrollIntoView({ behavior: "smooth", block: "start" });
      }, 0);
    } catch (err) {
      setError(
        err instanceof Error
          ? err.message
          : "Unable to generate payroll.",
      );
    } finally {
      setSaving(false);
    }
  }

  async function handleMarkPaid(id: number) {
    if (!isManagementRole) {
      setError("Only HR, Admin or Super Admin users can mark payroll as paid.");
      return;
    }

    setError("");
    setMessage("");

    try {
      await markPayrollPaid(id);
      setMessage("Payroll marked as paid.");
      await loadData();
    } catch (err) {
      setError(
        err instanceof Error
          ? err.message
          : "Unable to mark payroll as paid.",
      );
    }
  }

  async function handlePayslip(id: number) {
    setPayslipLoading(true);
    setError("");

    try {
      const data = await getPayslip(id);
      setPayslip(data);
    } catch (err) {
      setError(
        err instanceof Error
          ? err.message
          : "Unable to load payslip.",
      );
    } finally {
      setPayslipLoading(false);
    }
  }

  async function handleDownloadPdf(target: {
    payrollId: number;
    employeeCode: string;
    payMonth: string;
    companyCode?: string;
  }) {
    setDownloadingId(target.payrollId);
    setError("");
    setMessage("");

    try {
      const pdf = await downloadPayslipPdf(target.payrollId);

      const url = window.URL.createObjectURL(pdf);
      const link = document.createElement("a");

      link.href = url;
      const companyPrefix = (target.companyCode || "CYOND")
        .trim()
        .replace(/[^A-Za-z0-9]+/g, "");

      link.download =
        `${companyPrefix}-Payslip-${target.employeeCode}-${target.payMonth}.pdf`;

      document.body.appendChild(link);
      link.click();
      link.remove();

      window.URL.revokeObjectURL(url);
      setMessage("Payslip downloaded.");
    } catch (err) {
      setError(
        err instanceof Error
          ? err.message
          : "Unable to download payslip PDF.",
      );
    } finally {
      setDownloadingId(null);
    }
  }

  async function handleEmailPayslip(payrollId: number) {
    setEmailingId(payrollId);
    setError("");
    setMessage("");

    try {
      await emailPayslip(payrollId);
      setMessage("Payslip emailed only to this employee.");
    } catch (err) {
      setError(
        err instanceof Error
          ? err.message
          : "Unable to email payslip.",
      );
    } finally {
      setEmailingId(null);
    }
  }


  return (
    <section className="employees-page">
      <div className="employees-header">
        <div>
          <p className="page-eyebrow">{selectedCompany === "GORLE" ? "Gorle Group" : selectedCompany === "CYOND" ? "CYOND" : selectedCompany}</p>
          <h1>{isPersonalPayroll ? "My Pay" : "Payroll"}</h1>
          <p>
            {isPersonalPayroll
              ? "Download your payslip."
              : "Download a payslip, or email that payslip to the employee."}
          </p>
        </div>
        {isManagementRole && (
          <button
            type="button"
            className="payroll-compact-toggle"
            onClick={() => navigate("/working-hours")}
          >
            Working Hours Settings
          </button>
        )}
      </div>

      {message && (
        <div role="status" className="payroll-message">
          {message}
        </div>
      )}

      {error && (
        <div role="alert" className="payroll-error">
          {error}
        </div>
      )}

      {isManagementRole && (
        <div className="ux-steps" aria-label="Payroll steps">
          <button type="button" onClick={() => navigate("/attendance")}>1 Attendance</button>
          <button type="button" onClick={() => document.getElementById("payroll-inputs")?.scrollIntoView({ behavior: "smooth", block: "start" })}>2 Inputs</button>
          <button type="button" onClick={() => void handleGenerateFromHours()}>3 Calculate</button>
          <button type="button" onClick={() => document.getElementById("payroll-records")?.scrollIntoView({ behavior: "smooth", block: "start" })}>4 Review</button>
          <button type="button" onClick={() => document.getElementById("payroll-records")?.scrollIntoView({ behavior: "smooth", block: "start" })}>5 Payslips</button>
        </div>
      )}

      {isManagementRole && (
        <section className={`employees-panel payroll-annual-summary ${summaryCompact ? "is-compact" : ""}`}>
          <div className="panel-header">
            <div>
              <p className="page-eyebrow">ANNUAL OVERVIEW</p>
              <h2>Monthly Payroll Summary</h2>
              <p>Monthly employee count, gross salary and net salary by company.</p>
            </div>
            <button type="button" className="payroll-compact-toggle" aria-pressed={summaryCompact} onClick={() => setSummaryCompact((value) => !value)}>{summaryCompact ? "Full View" : "Compact View"}</button>
            <label>
              Year
              <select value={summaryYear} onChange={(event) => setSummaryYear(event.target.value)}>
                {Array.from({ length: 7 }, (_, index) => String(new Date().getFullYear() - 3 + index)).map((year) => (
                  <option key={year} value={year}>{year}</option>
                ))}
              </select>
            </label>
          </div>

          {monthlyPayrollSummary.map((company) => (
            <div className="payroll-company-summary" key={company.code}>
              <h3>{company.name}</h3>
              <div className="employees-table-wrap">
                <table className="employees-table">
                  <thead>
                    <tr>
                      <th>Month</th>
                      <th>Total Employees</th>
                      <th>Gross Salary</th>
                      <th>Net Salary</th>
                    </tr>
                  </thead>
                  <tbody>
                    {company.months.map((item) => (
                      <tr key={item.month}>
                        <td>{item.label}</td>
                        <td>{item.employeeCount}</td>
                        <td>{money(item.gross)}</td>
                        <td>{money(item.net)}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            </div>
          ))}
        </section>
      )}
      <div className="ux-balances">
        <article>
          <span>Employees</span>
          <strong>{companyEmployees.length}</strong>
        </article>
        <article>
          <span>Gross</span>
          <strong>{money(visibleRecords.reduce((sum, record) => sum + Number(record.grossSalary || 0), 0))}</strong>
        </article>
        <article>
          <span>Deductions</span>
          <strong>{money(visibleRecords.reduce((sum, record) => sum + Number(record.deductions || 0), 0))}</strong>
        </article>
        <article>
          <span>Net pay</span>
          <strong>{money(visibleRecords.reduce((sum, record) => sum + Number(record.netSalary || 0), 0))}</strong>
        </article>
        <article>
          <span>Flags</span>
          <strong>{visibleRecords.filter((record) => Number(record.deductions || 0) > 0).length}</strong>
        </article>
      </div>

      {isManagementRole && (
        <div className="employees-panel" id="payroll-inputs">
          <div className="panel-header">
            <div>
              <p className="page-eyebrow">Payroll</p>
            <h2>Create Salary Record</h2>
            <p>
              CTC is the yearly amount. One month is that amount divided by 12, then split the same way for everyone: basic 61%, HRA 30%, conveyance 3.6%, medical 2.8%, other allowance 2.6%. Incentives are extra. Those earnings are then paid from the actual working hours.
            </p>
          </div>
            <button
              type="button"
              className="payroll-compact-toggle"
              onClick={() => navigate("/working-hours")}
            >
              Working Hours Settings
            </button>
        </div>

          <div className="payroll-attendance-import">
            <div>
              <strong>Generate from working hours</strong>
              <span>
                Uses recorded working hours in {payMonth}, including current manual-attendance sessions. The monthly CTC amount is paid in proportion to those hours. Paid records are not changed.
              </span>
            </div>
            <button
              type="button"
              className="primary-button"
              onClick={() => void handleGenerateFromHours()}
              disabled={generatingFromHours}
            >
              {generatingFromHours ? "Calculating..." : "Calculate pay from attendance"}
            </button>
          </div>


        <form id="payroll-form" className="payroll-salary-form" onSubmit={handleGenerate}>
          <div className="employee-filters">
            <label>
              Search employees
              <input
                type="search"
                placeholder="Search name or employee code"
                value={employeeSearch}
                onChange={(event) => setEmployeeSearch(event.target.value)}
              />
            </label>
            <label>
              Employee
              <select
                required
                value={selectedEmployee}
                onChange={(event) =>
                  { autoRequest.current++; setAutoComponents(null); setCtc(""); setSelectedEmployee(event.target.value); }
                }
              >
                <option value="">Choose an employee</option>

                {companyEmployees.filter((employee) =>
                  String(employee.id) === selectedEmployee ||
                  `${employee.employeeCode} ${employee.fullName}`.toLowerCase().includes(employeeSearch.trim().toLowerCase()),
                ).map((employee) => (
                  <option key={employee.id} value={employee.id}>
                    {employee.employeeCode} - {employee.fullName}
                  </option>
                ))}
              </select>
            </label>

            {selectedEmployeeData && (
              <div className="payroll-employee-summary">
                <div>
                  <span>Department</span>
                  <strong>{selectedEmployeeData.department}</strong>
                </div>
                <div>
                  <span>Designation</span>
                  <strong>{selectedEmployeeData.designation}</strong>
                </div>
                <div>
                  <span>{selectedEmployeeData.annualCtc != null ? "Stored annual CTC" : "Legacy monthly salary"}</span>
                  <strong>{money(selectedEmployeeData.annualCtc ?? selectedEmployeeData.baseSalary)}</strong>
                </div>
                <div>
                  <span>Status</span>
                  <strong>
                    {(selectedEmployeeData.lifecycleStatus ?? "UNKNOWN").replaceAll(
                      "_",
                      " ",
                    )}
                  </strong>
                </div>
              </div>
            )}

            <label>
              Pay Month
              <input
                required
                type="month"
                value={payMonth}
                onChange={(event) => { autoRequest.current++; setAutoComponents(null); setPayMonth(event.target.value); }}
              />
            </label>

            <label className="payroll-auto-toggle">
              Auto from Attendance
              <div className="payroll-auto-toggle-row">
                <input
                  type="checkbox"
                  checked={autoFromAttendance}
                  onChange={(event) =>
                    setAutoFromAttendance(event.target.checked)
                  }
                />
                <span>
                  Completed attendance determines earnings. Overtime hours are shown separately.
                </span>
              </div>
            </label>

            {selectedEmployee && (
              <div className="payroll-attendance-block">
                <button
                  type="button"
                  className="secondary-button"
                  onClick={() =>
                    void loadAutoComponents(selectedEmployee, payMonth)
                  }
                  disabled={autoComponentsLoading}
                >
                  {autoComponentsLoading
                    ? "Calculating..."
                    : "Refresh Attendance Calculation"}
                </button>

                {autoComponents && (
                  <div className="payroll-attendance-summary">
                    <strong>
                      Attendance &amp; CTC calculation for {autoComponents.employeeCode}
                    </strong>
                    <div className="payroll-breakdown-grid">
                      <div><span>Monthly CTC</span><strong>{money(autoComponents.monthlyCtc)}</strong></div>
                      <div><span>Total working days</span><strong>{autoComponents.businessDays}</strong></div>
                      <div><span>Actual working days</span><strong>{autoComponents.actualWorkingDays}</strong></div>
                      <div><span>Total working hours</span><strong>{(autoComponents.workedMinutes / 60).toFixed(2)}h</strong></div>
                      <div><span>Daily working hours</span><strong>{autoComponents.dailyWorkingHours.toFixed(2)}h</strong></div>
                      <div><span>Daily earnings</span><strong>{money(autoComponents.dailyEarnings)}</strong></div>
                      <div><span>Unpaid overtime</span><strong>{hoursMinutes(autoComponents.overtimeMinutes)}</strong></div>
                      <div className="payroll-payable"><span>Monthly payable salary</span><strong>{money(autoComponents.monthlyPayable)}</strong></div>
                    </div>

                    <div className="payroll-penalty-summary">
                      <strong>Attendance flag deductions</strong>

                      <div className="payroll-penalty-stats">
                        <div>
                          <span>Total deducted time</span>
                          <strong>{hoursMinutes(autoComponents.attendancePenaltyMinutes ?? 0)}</strong>
                        </div>
                        <div>
                          <span>Flag-based salary deduction</span>
                          <strong>{money(autoComponents.attendancePenaltyDeduction ?? 0)}</strong>
                        </div>
                        <div>
                          <span>Late flags</span>
                          <strong>{autoComponents.lateFlagCount ?? 0}</strong>
                        </div>
                        <div>
                          <span>Yellow flags</span>
                          <strong>{autoComponents.yellowFlagCount ?? 0}</strong>
                        </div>
                        <div>
                          <span>Red flags</span>
                          <strong>{autoComponents.redFlagCount ?? 0}</strong>
                        </div>
                      </div>

                      <p>
                        Attendance deductions are already included in the payroll-eligible hours calculation.
                        They are displayed here for transparency and are not deducted a second time.
                      </p>

                      {(autoComponents.attendancePenaltyDetails ?? []).length > 0 ? (
                        <div className="payroll-penalty-details">
                          <strong>Date-wise attendance flags</strong>

                          {(autoComponents.attendancePenaltyDetails ?? []).map((detail, index) => (
                            <div
                              className="payroll-penalty-row"
                              key={`${detail.attendanceDate}-${index}`}
                            >
                              <div>
                                <strong>{detail.attendanceDate}</strong>
                                <span>
                                  {[
                                    detail.lateWarning ? "Late warning" : null,
                                    detail.yellowFlag ? "Yellow flag" : null,
                                    detail.redFlag ? "Red flag" : null
                                  ].filter(Boolean).join(" Â· ") || "Attendance flag"}
                                </span>
                              </div>

                              <div className="payroll-penalty-time">
                                <strong>{hoursMinutes(detail.deductedMinutes ?? 0)}</strong>
                                <span>Deducted</span>
                              </div>

                              <p>
                                {detail.penaltyNote?.trim()
                                  ? detail.penaltyNote
                                  : detail.deductedMinutes > 0
                                    ? "Attendance penalty applied."
                                    : "Flag recorded; monthly penalty threshold not reached on this date."}
                              </p>
                            </div>
                          ))}
                        </div>
                      ) : (
                        <p>No attendance flag deductions recorded for this month.</p>
                      )}
                    </div>

                    <span>
                      {payMonth}: {autoComponents.businessDays} scheduled working days, {autoComponents.presentDays} present days. Total worked {hoursMinutes(autoComponents.workedMinutes)}; payroll-eligible {hoursMinutes(autoComponents.payableWorkedMinutes ?? autoComponents.workedMinutes)}; expected monthly hours {hoursMinutes(autoComponents.expectedWorkMinutes)}; approved paid casual leave {hoursMinutes(autoComponents.paidLeaveMinutes)}.
                      {ctc.trim() ? ` Yearly CTC ${money(Number(ctc))}. One month is ${money(Number(ctc) / 12)}.` : selectedEmployeeData?.annualCtc != null ? ` Stored yearly CTC ${money(selectedEmployeeData.annualCtc)}. One month is ${money(selectedEmployeeData.annualCtc / 12)}.` : selectedEmployeeData?.baseSalary ? ` Legacy monthly salary ${money(selectedEmployeeData.baseSalary)}.` : " Enter or save a yearly CTC before pay can be calculated."}
                    </span>
                    <span>
                      Monthly salary is calculated from total eligible working hours for the entire month. Daily punches are combined; one day is never calculated or saved separately.
                    </span>
                    <span>
                      Daily earnings are based on monthly salary divided by this employee's scheduled working days. Overtime {hoursMinutes(autoComponents.overtimeMinutes)} is shown separately and is not added to CTC earnings.
                    </span>
                  </div>
                )}
              </div>
            )}

          </div>
          {(() => {
            const yearly = Number(ctc);
            const monthAmount = ctc.trim() && Number.isFinite(yearly) && yearly > 0
              ? yearly / 12
              : selectedEmployeeData?.annualCtc != null
                ? selectedEmployeeData.annualCtc / 12
                : selectedEmployeeData?.baseSalary || 0;
            const ratio = !autoFromAttendance
              ? 1
              : autoComponents && autoComponents.expectedWorkMinutes > 0
                ? Math.min(1, Math.max(0, ((autoComponents.payableWorkedMinutes ?? autoComponents.workedMinutes) + autoComponents.paidLeaveMinutes) / autoComponents.expectedWorkMinutes))
                : 0;
            const earned = monthAmount * ratio;
                        const isEditing = editingRecordId !== null;
            const basicAmount = isEditing ? Number(basicSalary) || 0 : earned * 0.61;
            const hraAmount = isEditing ? Number(hra) || 0 : earned * 0.30;
            const conveyanceAmount = isEditing ? Number(conveyance) || 0 : earned * 0.036;
            const medicalAmount = isEditing ? Number(medical) || 0 : earned * 0.028;
            const otherAllowanceAmount = isEditing ? Number(otherAllowance) || 0 : earned * 0.026;

            const incentiveAmount = Number(bonus) || 0;
            const effectiveLeaveDeduction = Number(leaveDeduction) || 0;

            const deductionAmount =
              (Number(pf) || 0) +
              (Number(insurance) || 0) +
              (Number(professionalTax) || 0) +
              (Number(tds) || 0) +
              (Number(otherDeductions) || 0) +
              effectiveLeaveDeduction;

            const totalEarnings =
              basicAmount +
              hraAmount +
              conveyanceAmount +
              medicalAmount +
              otherAllowanceAmount +
              incentiveAmount;

            const netPay = totalEarnings - deductionAmount;
            const eligibleMinutes = !autoFromAttendance
              ? (autoComponents?.expectedWorkMinutes ?? 14040)
              : autoComponents
                ? (autoComponents.payableWorkedMinutes ?? autoComponents.workedMinutes) + autoComponents.paidLeaveMinutes
                : 0;
            const shown = (amount: number) => (monthAmount > 0 || amount > 0 ? money(amount) : money(0));
            return (
              <div className="pay-columns">
                <section>
                  <h3>Gross</h3>
                  <label>
                    Annual CTC
                    <input min="0" type="number" step="0.01" value={ctc} onChange={(event) => setCtc(event.target.value)} placeholder="Yearly amount" />
                    <small>Optional override for this payroll record; edit the employee to change their stored CTC.</small>
                  </label>
                  <label>
                    One month
                    <input readOnly value={shown(monthAmount)} />
                  </label>
                  <small>
                    {autoFromAttendance
                      ? autoComponents && autoComponents.expectedWorkMinutes > 0
                        ? `Hourly rate: ${money(monthAmount)} / ${hoursMinutes(autoComponents.expectedWorkMinutes)} expected = ${money(monthAmount * 60 / autoComponents.expectedWorkMinutes)} per hour. Formula: ${hoursMinutes(eligibleMinutes)} x ${money(monthAmount * 60 / autoComponents.expectedWorkMinutes)} = ${money(monthAmount * eligibleMinutes / autoComponents.expectedWorkMinutes)} before deductions.`
                        : "Waiting for this month's scheduled working hours to calculate the attendance-based amount."
                      : `Attendance-independent earnings: full monthly CTC of ${money(monthAmount)} before deductions.`}
                  </small>
                </section>
                <section>
                  <h3>Earnings</h3>
                  <label>
                    Basic
                    <input min="0" type={isEditing ? "number" : "text"} step="0.01"
                      value={isEditing ? basicSalary : shown(basicAmount)}
                      readOnly={!isEditing}
                      onChange={(event) => setBasicSalary(event.target.value)} />
                  </label>
                  <label>
                    HRA
                    <input min="0" type={isEditing ? "number" : "text"} step="0.01"
                      value={isEditing ? hra : shown(hraAmount)}
                      readOnly={!isEditing}
                      onChange={(event) => setHra(event.target.value)} />
                  </label>
                  <label>
                    Conveyance
                    <input min="0" type={isEditing ? "number" : "text"} step="0.01"
                      value={isEditing ? conveyance : shown(conveyanceAmount)}
                      readOnly={!isEditing}
                      onChange={(event) => setConveyance(event.target.value)} />
                  </label>
                  <label>
                    Medical
                    <input min="0" type={isEditing ? "number" : "text"} step="0.01"
                      value={isEditing ? medical : shown(medicalAmount)}
                      readOnly={!isEditing}
                      onChange={(event) => setMedical(event.target.value)} />
                  </label>
                  <label>
                    Other allowance
                    <input min="0" type={isEditing ? "number" : "text"} step="0.01"
                      value={isEditing ? otherAllowance : shown(otherAllowanceAmount)}
                      readOnly={!isEditing}
                      onChange={(event) => setOtherAllowance(event.target.value)} />
                  </label>
                  <label>
                    Incentives
                    <input min="0" type="number" step="0.01" value={bonus} onChange={(event) => setBonus(event.target.value)} placeholder="Extra, not part of the CTC" />
                  </label>
                  <label>Total earnings<input readOnly value={shown(totalEarnings)} /></label>
                </section>
                <section>
                  <h3>Deductions</h3>
                  <label>PF<input min="0" type="number" step="0.01" value={pf} onChange={(event) => setPf(event.target.value)} placeholder="0" /></label>
                  <label>Insurance<input min="0" type="number" step="0.01" value={insurance} onChange={(event) => setInsurance(event.target.value)} placeholder="0" /></label>
                  <label>Professional tax<input min="0" type="number" step="0.01" value={professionalTax} onChange={(event) => setProfessionalTax(event.target.value)} placeholder="0" /></label>
                  <label>TDS<input min="0" type="number" step="0.01" value={tds} onChange={(event) => setTds(event.target.value)} placeholder="0" /></label>
                  <label>Other deduction<input min="0" type="number" step="0.01" value={otherDeductions} onChange={(event) => setOtherDeductions(event.target.value)} placeholder="0" /></label>
                  <label>
                    Leave deduction
                    <input min="0" type="number" step="0.01" value={leaveDeduction} onChange={(event) => setLeaveDeduction(event.target.value)} placeholder="0" />
                  </label>
                  <label>Total deductions<input readOnly value={money(deductionAmount)} /></label>
                  <label>
                    Net salary after deductions
                    <input readOnly value={shown(Math.max(0, netPay))} />
                  </label>
                  {netPay < 0 && <small role="alert">Deductions cannot exceed total earnings.</small>}
                </section>
              </div>
            );
          })()}

          <button
            type="submit"
            className="primary-action"
            disabled={
              saving ||
              payrollEmployees.length === 0 ||
              !selectedEmployee ||
              (autoFromAttendance &&
                (!autoComponents ||
                  (autoComponents.expectedWorkMinutes > 0 &&
                    (autoComponents.payableWorkedMinutes ?? autoComponents.workedMinutes) +
                      autoComponents.paidLeaveMinutes <= 0)))
            }
          >
            {saving
              ? (editingRecordId !== null ? "Saving changes..." : "Generating...")
              : (editingRecordId !== null ? "Save Changes" : "Generate Salary Record")}
          </button>

          {editingRecordId !== null && (
            <button
              type="button"
              className="secondary-button"
              disabled={saving}
              onClick={handleCancelEdit}
            >
              Cancel Edit
            </button>
          )}
          </form>
        </div>
      )}

      <div className="employees-panel" id="payroll-records">
        <div className="panel-header">
          <div>
            <p className="page-eyebrow">Payroll Records</p>
            <h2>Salary Records</h2>
            <p>
              {isPersonalPayroll
                ? "Your salary records. Download a payslip here."
                : "Generated payroll records and payment status."}
            </p>
          </div>
          {isPersonalPayroll && (
            <div className="payroll-page-actions">
              <button
                type="button"
                className="primary-action"
                onClick={() => {
                  const latest = [...records].sort((a, b) => b.payMonth.localeCompare(a.payMonth))[0];
                  if (!latest) {
                    setError("No payslip yet. It appears after pay is calculated.");
                    return;
                  }
                  void handleDownloadPdf({
                    payrollId: latest.id,
                    employeeCode: latest.employee.employeeCode,
                    payMonth: latest.payMonth,
                    companyCode: latest.employee.companyCode,
                  });
                }}
                disabled={downloadingId !== null}
              >
                {downloadingId !== null ? "Downloading..." : "Download payslip"}
              </button>
            </div>
          )}
        </div>

        {loading ? (
          <div className="employee-empty-state">
            <strong>Loading payroll...</strong>
            <span>Fetching salary records from the backend.</span>
          </div>
        ) : visibleRecords.length === 0 ? (
          <div className="employee-empty-state">
            <strong>
              {isPersonalPayroll
                ? "No payslip yet"
                : `No payroll records for ${payMonth}`}
            </strong>
            <span>
              {isPersonalPayroll
                ? "Your payslip appears here after pay is calculated."
                : "Calculate pay from attendance for this month."}
            </span>
          </div>
        ) : (
          <div className="table-wrapper">
            <table className="employees-table payroll-records">
              <thead>
                <tr>
                  <th>Employee</th>
                  <th>Month</th>
                  {isManagementRole && <th>Worked / scheduled</th>}
                  {isManagementRole && <th>Extra hours</th>}
                  <th>Gross Salary</th>
                  {isManagementRole && <th>Annual / monthly CTC</th>}
                  {isManagementRole && <th>PF</th>}
                  {isManagementRole && <th>Insurance</th>}
                  {isManagementRole && <th>Professional tax</th>}
                  <th>Deductions</th>
                  <th>Net Salary</th>
                  <th>Status</th>
                  <th>Actions</th>
                </tr>
              </thead>

              <tbody>
                {visibleRecords.map((record) => (
                  <tr key={record.id}>
                    <td>
                      <strong>{record.employee.fullName}</strong>
                      <span>
                        {record.employee.employeeCode}
                      </span>
                    </td>

                    <td>{record.payMonth}</td>

                    {isManagementRole && (
                      <td>
                        {record.workedMinutes == null
                          ? "\u2014"
                          : `${hoursMinutes(record.workedMinutes)} / ${record.expectedWorkMinutes == null ? "\u2014" : hoursMinutes(record.expectedWorkMinutes)}`}
                      </td>
                    )}
                  {isManagementRole && <td>{record.overtimeMinutes == null ? "\u2014" : `${hoursMinutes(record.overtimeMinutes)} (unpaid)`}</td>}

                    <td>{money(record.grossSalary)}</td>
                  {isManagementRole && <td>{record.ctc ? `${money(record.ctc)} / ${money(record.ctc / 12)}` : "\u2014"}</td>}

                    {isManagementRole && <td>{money(record.pf)}</td>}
                    {isManagementRole && <td>{money(record.esi || 0)}</td>}
                    {isManagementRole && <td>{money(record.pt || 0)}</td>}

                    <td>{money(record.deductions)}</td>

                    <td>
                      <strong>{money(record.netSalary)}</strong>
                    </td>

                    <td>
                      <span
                        className={
                          record.status === "PAID"
                            ? "employee-status employee-status-active"
                            : "employee-status employee-status-probation"
                        }
                      >
                        {record.status}
                      </span>
                    </td>

                    <td>
                      <div className="payroll-row-actions">
                      <button
                        type="button"
                        className="primary-action"
                        onClick={() =>
                          void handleDownloadPdf({
                            payrollId: record.id,
                            employeeCode: record.employee.employeeCode,
                            payMonth: record.payMonth,
                            companyCode: record.employee.companyCode,
                          })
                        }
                        disabled={downloadingId === record.id}
                      >
                        {downloadingId === record.id
                          ? "Downloading..."
                          : "Download payslip"}
                      </button>

                      {isManagementRole && (
                        <button
                          type="button"
                          className="table-action"
                          onClick={() => void handleEmailPayslip(record.id)}
                          disabled={emailingId === record.id}
                        >
                          {emailingId === record.id
                            ? "Emailing..."
                            : "Email payslip"}
                        </button>
                      )}

                      <button
                        type="button"
                        className="table-action"
                        onClick={() =>
                          void handlePayslip(record.id)
                        }
                        disabled={payslipLoading}
                      >
                        View payslip
                      </button>

                      {isManagementRole && record.status !== "PAID" && (
                        <>
                          <button
                            type="button"
                            className="table-action"
                            onClick={() => handleEditPayroll(record)}
                            disabled={saving}
                          >
                            Edit
                          </button>
                          <button
                            type="button"
                            className="primary-action"
                            onClick={() => void handleMarkPaid(record.id)}
                          >
                            Mark paid
                          </button>
                        </>
                      )}
                      </div>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </div>

      {payslip && (
        <div className="employees-panel" id="payslip-preview">
          <div className="panel-header">
            <div>
              <p className="page-eyebrow">Payslip</p>
              <h2>
                {payslip.employeeName} - {payslip.payMonth}
              </h2>
              <p>
                {payslip.companyName || payslip.companyCode} | {payslip.employeeCode} | Status: {payslip.status}
              </p>
            </div>

            <div>
              <button
                type="button"
                className="primary-action"
                onClick={() =>
                  void handleDownloadPdf({
                    payrollId: payslip.payrollId,
                    employeeCode: payslip.employeeCode,
                    payMonth: payslip.payMonth,
                    companyCode: payslip.companyCode,
                  })
                }
                disabled={downloadingId === payslip.payrollId}
              >
                {downloadingId === payslip.payrollId
                  ? "Downloading..."
                  : "Download payslip"}
              </button>

              {isManagementRole && (
                <button
                  type="button"
                  className="table-action"
                  onClick={() => void handleEmailPayslip(payslip.payrollId)}
                  disabled={emailingId === payslip.payrollId}
                >
                  {emailingId === payslip.payrollId
                    ? "Emailing..."
                    : "Email payslip"}
                </button>
              )}

              <button
                type="button"
                className="table-action"
                onClick={() => setPayslip(null)}
              >
                Close
              </button>
            </div>
          </div>

          <p>
            Worked {((payslip.workedMinutes || 0) / 60).toFixed(1)}h of {((payslip.expectedWorkMinutes || 0) / 60).toFixed(1)}h. Earnings may also include approved paid casual leave.
          </p>
          <div className="employee-summary-grid">
            <div className="employee-summary-card">
              <span>Basic</span>
              <strong>{money(payslip.basicSalary)}</strong>
            </div>
            <div className="employee-summary-card">
              <span>HRA</span>
              <strong>{money(payslip.hra)}</strong>
            </div>
            <div className="employee-summary-card">
              <span>Conveyance</span>
              <strong>{money(payslip.conveyance || 0)}</strong>
            </div>
            <div className="employee-summary-card">
              <span>Medical</span>
              <strong>{money(payslip.medical || 0)}</strong>
            </div>
            <div className="employee-summary-card">
              <span>Other allowance</span>
              <strong>{money(payslip.otherAllowance || 0)}</strong>
            </div>
            <div className="employee-summary-card">
              <span>Incentives</span>
              <strong>{money(payslip.bonus)}</strong>
            </div>
            <div className="employee-summary-card">
              <span>Total earnings</span>
              <strong>{money(payslip.grossSalary)}</strong>
            </div>
            <div className="employee-summary-card">
              <span>PF</span>
              <strong>{money(payslip.pf)}</strong>
            </div>
            <div className="employee-summary-card">
              <span>Insurance</span>
              <strong>{money(payslip.esi || 0)}</strong>
            </div>
            <div className="employee-summary-card">
              <span>Professional tax</span>
              <strong>{money(payslip.pt || 0)}</strong>
            </div>
            <div className="employee-summary-card">
              <span>TDS</span>
              <strong>{money(payslip.taxAmount)}</strong>
            </div>
            <div className="employee-summary-card">
              <span>Other deduction</span>
              <strong>{money(payslip.otherDeductions)}</strong>
            </div>
            <div className="employee-summary-card">
              <span>Total deductions</span>
              <strong>{money(payslip.deductions)}</strong>
            </div>
            <div className="employee-summary-card">
              <span>Net pay</span>
              <strong>{money(payslip.netSalary)}</strong>
            </div>
          </div>
        </div>
      )}
    </section>
  );
}


