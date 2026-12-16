import { isCompanyMatch } from "../utils/company";
import { getWorkspaceCompany } from "../utils/workspace";
import "./Dashboard.css";
import { useEffect, useMemo, useState } from "react";
import { useNavigate, useSearchParams } from "react-router-dom";
import type { FormEvent } from "react";
import {
  createEmployee,
  getEmployees,
  resetEmployeePassword,
  updateEmployee,
  deleteEmployee,
  type EmployeeRequest,
  type EmployeeResponse,
  type EmployeeLifecycleStatus,
  type EmployeeRole,
} from "../api";

function statusLabel(status: EmployeeLifecycleStatus) {
  switch (status) {
    case "ACTIVE":
      return "Active";
    case "PENDING_ONBOARDING":
      return "Onboarding";
    case "PENDING_APPROVAL":
      return "Pending Approval";
    case "OFFBOARDING":
      return "Offboarding";
    case "OFFBOARDED":
      return "Offboarded";
    default:
      return status;
  }
}

function statusClass(status: EmployeeLifecycleStatus) {
  switch (status) {
    case "ACTIVE":
      return "employee-status employee-status-active";
    case "OFFBOARDING":
      return "employee-status employee-status-offboarding";
    case "PENDING_ONBOARDING":
      return "employee-status employee-status-probation";
    case "PENDING_APPROVAL":
      return "employee-status employee-status-notice";
    default:
      return "employee-status";
  }
}

function OrgChart({ people }: { people: EmployeeResponse[] }) {
  const ids = new Set(people.map((person) => person.id));
  const children = new Map<number, EmployeeResponse[]>();
  const roots: EmployeeResponse[] = [];
  const sorted = [...people].sort((left, right) =>
    left.employeeCode.localeCompare(right.employeeCode),
  );

  for (const person of sorted) {
    const managerId = person.reportingManagerId;
    if (managerId != null && ids.has(managerId)) {
      const reports = children.get(managerId) ?? [];
      reports.push(person);
      children.set(managerId, reports);
    } else {
      roots.push(person);
    }
  }

  const groups = new Map<string, EmployeeResponse[]>();
  for (const root of roots) {
    if (root.department.trim().toLowerCase() === "general") {
      continue;
    }
    const heads = groups.get(root.department) ?? [];
    heads.push(root);
    groups.set(root.department, heads);
  }

  function Node({ person }: { person: EmployeeResponse }) {
    const reports = children.get(person.id) ?? [];
    return (
      <li className="org-node">
        <div className="org-person">
          <strong>{person.fullName}</strong>
          <span>{person.designation || "No designation yet"}</span>
          <span className="org-dept">{person.employeeCode} · {person.department}</span>
        </div>
        {reports.length > 0 && (
          <ul className="org-reports">
            {reports.map((report) => (
              <Node key={report.id} person={report} />
            ))}
          </ul>
        )}
      </li>
    );
  }

  if (people.length === 0) {
    return null;
  }

  const treeRoots = [...groups.values()].flat();
  if (treeRoots.length === 1) {
    const root = treeRoots[0];
    const reports = children.get(root.id) ?? [];
    const branches = new Map<string, EmployeeResponse[]>();
    for (const person of reports) {
      const branch = person.department.trim() || "Team";
      const members = branches.get(branch) ?? [];
      members.push(person);
      branches.set(branch, members);
    }
    const branchEntries = [...branches.entries()].sort(([left], [right]) =>
      left.localeCompare(right),
    );
    return (
      <div className="org-chart">
        <section className="org-team org-root-card">
          <header className="org-head">
            <p>{root.department}</p>
            <h2>{root.fullName}</h2>
            <span>{root.designation}</span>
          </header>
        </section>
        <div className="org-branches">
          {branchEntries.map(([department, heads]) => (
            <section key={department} className="org-team">
              <header className="org-head">
                <p>{department}</p>
              </header>
              <ul className="org-reports org-roots">
                {heads.map((person) => (
                  <Node key={person.id} person={person} />
                ))}
              </ul>
            </section>
          ))}
        </div>
      </div>
    );
  }

  return (
    <div className="org-chart">
      {[...groups.entries()].map(([department, heads]) => (
          <section key={department} className="org-team">
            <header className="org-head">
              <p>{department}</p>
            </header>
            <ul className="org-reports org-roots">
              {heads.map((person) => (
                <Node key={person.id} person={person} />
              ))}
            </ul>
          </section>
      ))}
    </div>
  );
}

const TEAM_ORDER = [
  "HR",
  "TEAM-A",
  "TEAM-B",
  "TEAM-D",
  "TEAM-E",
  "TEAM-G",
  "Architecture",
  "Admin",
  "Operations",
  "Sales",
  "Software",
  "Technical",
];

function teamGroups(people: EmployeeResponse[]) {
  const groups = new Map<string, EmployeeResponse[]>();
  for (const person of people) {
    const name = person.department?.trim() || "Team";
    const rows = groups.get(name) ?? [];
    rows.push(person);
    groups.set(name, rows);
  }
  return [...groups.entries()].sort(([left], [right]) => {
    const leftAt = TEAM_ORDER.indexOf(left);
    const rightAt = TEAM_ORDER.indexOf(right);
    if (leftAt === -1 && rightAt === -1) return left.localeCompare(right);
    if (leftAt === -1) return 1;
    if (rightAt === -1) return -1;
    return leftAt - rightAt;
  });
}

function TeamBoard({ people }: { people: EmployeeResponse[] }) {
  if (people.length === 0) {
    return <p className="hr-empty">No employees in this company.</p>;
  }
  return (
    <div className="team-board">
      {teamGroups(people).map(([department, members]) => (
        <article key={department} className="team-card">
          <h3>{department}</h3>
          <ul>
            {members.map((person) => (
              <li key={person.id}>
                <strong>{person.fullName}</strong>
                <span>
                  {[
                    person.designation || person.roleType,
                    person.roleType === "MANAGER" ? "Manager" : null,
                    person.employeeCode,
                  ].filter(Boolean).join(" · ")}
                </span>
              </li>
            ))}
          </ul>
        </article>
      ))}
    </div>
  );
}

function roleLabel(role: EmployeeRole) {
  switch (role) {
    case "ADMIN":
      return "Admin";
    case "HR":
      return "HR";
    case "MANAGER":
      return "Manager";
    case "EMPLOYEE":
      return "Employee";
    default:
      return role;
  }
}

function formatJoined(value?: string) {
  if (!value) {
    return "—";
  }
  const parsed = new Date(`${value.slice(0, 10)}T00:00:00`);
  if (Number.isNaN(parsed.getTime())) {
    return value;
  }
  return parsed.toLocaleDateString("en-IN", {
    day: "2-digit",
    month: "short",
    year: "numeric",
  });
}

function initials(name: string) {
  return name
    .trim()
    .split(/\s+/)
    .slice(0, 2)
    .map((part) => part.charAt(0).toUpperCase())
    .join("");
}

const emptyForm: EmployeeRequest = {
  employeeCode: "",
  fullName: "",
  email: "",
  phone: "",
  accountNumber: "",
  password: "",
  roleType: "EMPLOYEE",
  department: "",
  designation: "",
  joiningDate: "",
  baseSalary: 0,
  active: true,
  companyCode: "CYOND",
  team: "",
};

function getStoredRole() {
  return localStorage.getItem("nexushr_role") || "EMPLOYEE";
}

function canManageEmployees(role: string) {
  return role === "ADMIN" || role === "SUPER_ADMIN" || role === "HR" || role === "MANAGER";
}

function matchesLifecycle(status: string, lifecycle?: string) {
  if (status === "All Statuses") {
    return true;
  }
  if (status === "Onboarding") {
    return lifecycle === "PENDING_ONBOARDING" || lifecycle === "PENDING_APPROVAL";
  }
  if (status === "Active") {
    return lifecycle === "ACTIVE";
  }
  if (status === "Offboarding") {
    return lifecycle === "OFFBOARDING";
  }
  if (status === "Offboarded") {
    return lifecycle === "OFFBOARDED";
  }
  return lifecycle !== undefined && statusLabel(lifecycle as EmployeeLifecycleStatus) === status;
}

export default function Employees() {
  const navigate = useNavigate();
  const [searchParams] = useSearchParams();

  const [employees, setEmployees] = useState<EmployeeResponse[]>([]);
  const [search, setSearch] = useState("");
  const [department, setDepartment] = useState("All Departments");
  const [status, setStatus] = useState(searchParams.get("status") || "All Statuses");

  useEffect(() => {
    const next = searchParams.get("status");
    if (next) {
      setStatus(next);
    }
  }, [searchParams]);
  const company = getWorkspaceCompany() ?? "CYOND";
  const [role] = useState(getStoredRole);
  const scope = company;
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  const [showCreateForm, setShowCreateForm] = useState(false);
  const [form, setForm] = useState<EmployeeRequest>(emptyForm);
  const [saving, setSaving] = useState(false);
  const [saveError, setSaveError] = useState("");
  const [resetNotice, setResetNotice] = useState("");

  const managementAccess = canManageEmployees(role);
  const canEditDeleteEmployees = role === "HR" || role === "ADMIN" || role === "SUPER_ADMIN";

  const [editingEmployeeId, setEditingEmployeeId] =
    useState<number | null>(null);
  const [showDeleteConfirm, setShowDeleteConfirm] =
    useState(false);
  const [employeeToDelete, setEmployeeToDelete] =
    useState<EmployeeResponse | null>(null);

  async function loadEmployees() {
    if (!managementAccess) {
      setEmployees([]);
      setLoading(false);
      setError("");
      return;
    }

    setLoading(true);
    setError("");

    try {
      const data = await getEmployees();
      setEmployees(data);
    } catch (err) {
      setError(
        err instanceof Error
          ? err.message
          : "Unable to load employees.",
      );
    } finally {
      setLoading(false);
    }
  }

  useEffect(() => {
    const refresh = () => {
      if (document.visibilityState === "visible" && managementAccess) {
        void getEmployees().then(setEmployees).catch(() => undefined);
      }
    };
    document.addEventListener("visibilitychange", refresh);
    return () => document.removeEventListener("visibilitychange", refresh);
  }, [managementAccess]);

  useEffect(() => {
    let cancelled = false;

    if (!managementAccess) {
      setEmployees([]);
      setLoading(false);
      setError("");
      return;
    }

    setLoading(true);
    setError("");

    getEmployees()
      .then((data) => {
        if (!cancelled) {
          setEmployees(data);
        }
      })
      .catch((err) => {
        if (!cancelled) {
          setError(
            err instanceof Error
              ? err.message
              : "Unable to load employees.",
          );
        }
      })
      .finally(() => {
        if (!cancelled) {
          setLoading(false);
        }
      });

    return () => {
      cancelled = true;
    };
  }, [managementAccess]);

  const departments = useMemo(
    () =>
      Array.from(
        new Set(
          employees
            .map((employee) => employee.department)
            .filter(Boolean),
        ),
      ).sort(),
    [employees],
  );

  const filteredEmployees = useMemo(() => {
    const query = search.trim().toLowerCase();

    return employees.filter((employee) => {
      const matchesSearch =
        !query ||
        employee.fullName.toLowerCase().includes(query) ||
        employee.employeeCode.toLowerCase().includes(query) ||
        employee.email.toLowerCase().includes(query) ||
        employee.designation.toLowerCase().includes(query);

      const matchesDepartment =
        department === "All Departments" ||
        employee.department === department;

      const matchesStatus = matchesLifecycle(status, employee.lifecycleStatus);

      const matchesCompany =
        isCompanyMatch(employee.companyCode, scope);

      return (        matchesSearch &&
        matchesDepartment &&
        matchesStatus &&
        matchesCompany
      );
    });
  }, [employees, search, department, status, scope]);

  const companyPeople = useMemo(
    () => employees.filter((employee) => isCompanyMatch(employee.companyCode, scope)),
    [employees, scope],
  );
  const hierarchyPeople = companyPeople.filter((person) => person.active !== false);

  const activeCount = companyPeople.filter(
    (employee) => employee.lifecycleStatus === "ACTIVE",
  ).length;

  const onboardingCount = companyPeople.filter(
    (employee) =>
      employee.lifecycleStatus === "PENDING_ONBOARDING" ||
      employee.lifecycleStatus === "PENDING_APPROVAL",
  ).length;

  const offboardingCount = companyPeople.filter(
    (employee) => employee.lifecycleStatus === "OFFBOARDING",
  ).length;

  const offboardedCount = companyPeople.filter(
    (employee) => employee.lifecycleStatus === "OFFBOARDED",
  ).length;

  const [directoryView, setDirectoryView] = useState<"list" | "teams" | "chart" | "joiners">("list");
  const [listOpen, setListOpen] = useState(false);
  const [page, setPage] = useState(1);
  const pageSize = 25;
  const directoryRows = directoryView === "joiners"
    ? filteredEmployees.filter((employee) =>
        employee.lifecycleStatus === "PENDING_ONBOARDING"
        || employee.lifecycleStatus === "PENDING_APPROVAL"
        || employee.lifecycleStatus === "OFFBOARDING",
      )
    : filteredEmployees;
  const pageCount = Math.max(1, Math.ceil(directoryRows.length / pageSize));
  const safePage = Math.min(page, pageCount);
  const pageRows = directoryRows.slice((safePage - 1) * pageSize, safePage * pageSize);
  const shownRows = listOpen ? pageRows : pageRows.slice(0, 6);

  function updateForm<K extends keyof EmployeeRequest>(
    field: K,
    value: EmployeeRequest[K],
  ) {
    setForm((current) => ({
      ...current,
      [field]: value,
    }));
  }

  function handleEditEmployee(employee: EmployeeResponse) {
    if (!canEditDeleteEmployees) {
      return;
    }

    setSaveError("");
    setEditingEmployeeId(employee.id);

    setForm({
      employeeCode: employee.employeeCode,
      fullName: employee.fullName,
      email: employee.email,
      phone: employee.phone ?? "",
      accountNumber: employee.accountNumber ?? "",
      password: "",
      roleType: employee.roleType,
      department: employee.department,
      designation: employee.designation,
      joiningDate: employee.joiningDate,
      baseSalary: employee.baseSalary,
      annualCtc: employee.annualCtc ?? undefined,
      active: employee.active,
      companyCode: employee.companyCode || "CYOND",
      reportingManagerId: employee.reportingManagerId ?? 0,
      team: employee.team ?? "",
    });

    setShowCreateForm(true);
  }

  function handleDeleteEmployee(employee: EmployeeResponse) {
    if (!canEditDeleteEmployees) {
      return;
    }

    setEmployeeToDelete(employee);
    setShowDeleteConfirm(true);
  }

  async function handleResetPassword(employee: EmployeeResponse) {
    if (!canEditDeleteEmployees) {
      return;
    }
    if (!window.confirm(`Reset the password for ${employee.fullName}? They must choose a new password at the next sign-in.`)) {
      return;
    }
    setSaveError("");
    setResetNotice("");
    try {
      const result = await resetEmployeePassword(employee.id);
      setResetNotice(result.message);
    } catch (err) {
      setSaveError(err instanceof Error ? err.message : "Unable to reset the password.");
    }
  }

  async function confirmDeleteEmployee() {
    if (!canEditDeleteEmployees || !employeeToDelete) {
      return;
    }

    setSaving(true);
    setSaveError("");

    try {
      await deleteEmployee(employeeToDelete.id);

      setShowDeleteConfirm(false);
      setEmployeeToDelete(null);
      setResetNotice("Employee deleted.");

      await loadEmployees();
    } catch (err) {
      setSaveError(
        err instanceof Error
          ? err.message
          : "Unable to delete employee.",
      );
    } finally {
      setSaving(false);
    }
  }

  async function handleCreateEmployee(event: FormEvent) {
    event.preventDefault();

    if (!managementAccess || saving) {
      return;
    }

    setSaving(true);
    setSaveError("");

    const companyCode = editingEmployeeId !== null
      ? form.companyCode
      : (getWorkspaceCompany() ?? "CYOND");
    const email = form.email.trim().toLowerCase();
    const employeeData: EmployeeRequest = editingEmployeeId !== null
      ? {
          ...form,
          employeeCode: form.employeeCode.trim(),
          fullName: form.fullName.trim(),
          email,
          phone: form.phone?.trim() || "",
          accountNumber: form.accountNumber?.trim() || "",
          department: form.department.trim(),
          designation: form.designation.trim(),
          companyCode,
        }
      : {
          employeeCode: form.employeeCode.trim(),
          fullName: form.employeeCode.trim(),
          email,
          phone: "",
          accountNumber: "",
          password: "",
          roleType: "EMPLOYEE",
          department: form.department.trim() || form.designation.trim(),
          designation: form.designation.trim(),
          joiningDate: new Date().toISOString().slice(0, 10),
          baseSalary: 0,
          annualCtc: form.annualCtc,
          active: true,
          companyCode,
          starterAccount: true,
          reportingManagerId: form.reportingManagerId,
        };

    try {
      if (editingEmployeeId !== null) {
        await updateEmployee(editingEmployeeId, employeeData);
      } else {
        await createEmployee(employeeData);
      }

      setForm({ ...emptyForm });
      setShowCreateForm(false);
      setEditingEmployeeId(null);
      if (editingEmployeeId === null) {
        setResetNotice("Employee added. A unique temporary password has been emailed to the employee. They must set their own new password after signing in.");
      }

      await loadEmployees();
    } catch (err) {
      setSaveError(
        err instanceof Error
          ? err.message
          : editingEmployeeId !== null
            ? "Unable to update employee."
            : "Unable to create employee.",
      );
    } finally {
      setSaving(false);
    }
  }

  if (!managementAccess) {
    return (
      <section className="employees-page">
        <div className="employees-header">
          <div>
            <p className="page-eyebrow">Directory</p>
            <h1>Employees</h1>
            <p>Employee directory access is restricted to authorized HR users.</p>
          </div>
        </div>

        <div className="employees-panel">
          <div className="employee-empty-state" role="status">
            <strong>Employee management access required</strong>
            <span>
              Your account does not have permission to view or manage the
              organization-wide employee directory.
            </span>
            <button
              type="button"
              className="table-action"
              onClick={() => navigate("/")}
            >
              Return to Dashboard
            </button>
          </div>
        </div>
      </section>
    );
  }

  return (
    <section className="employees-page">
      <div className="employees-header">
        <div>
          <p className="page-eyebrow">Directory</p>
          <h1>Employees</h1>
          <p>
            People in this company.
          </p>
        </div>

        <button
          type="button"
          className="primary-action"
          onClick={() => {
            setSaveError("");
            setShowCreateForm(true);
          }}
        >
          <span aria-hidden="true">+</span>
          Add employee
        </button>
      </div>

      <div className="employees-panel hierarchy-panel">
        <div className="panel-header">
          <h2>Teams</h2>
          <p>Teams in this company, with name, role, and employee code.</p>
        </div>
        <TeamBoard people={hierarchyPeople} />
      </div>

      <div className="ux-tabs">
        <button type="button" className={directoryView === "list" ? "active" : ""} onClick={() => setDirectoryView("list")}>List</button>
        <button type="button" className={directoryView === "teams" ? "active" : ""} onClick={() => setDirectoryView("teams")}>Teams</button>
        <button type="button" className={directoryView === "chart" ? "active" : ""} onClick={() => setDirectoryView("chart")}>Org chart</button>
        <button type="button" className={directoryView === "joiners" ? "active" : ""} onClick={() => { setDirectoryView("joiners"); setPage(1); }}>Joiners and exits</button>
      </div>

      {directoryView === "teams" && (
        <div className="employees-panel">
          <div className="panel-header">
            <h2>Team directory</h2>
            <p>Every team in this company.</p>
          </div>
          <TeamBoard people={hierarchyPeople} />
        </div>
      )}

      {directoryView === "chart" && (
      <OrgChart
        people={employees.filter((employee) =>
          isCompanyMatch(employee.companyCode, scope),
        )}
      />
      )}

      <div className="employee-summary-grid">
        <div className="employee-summary-card">
          <span>Total Employees</span>
          <strong>{companyPeople.length}</strong>
        </div>

        <button type="button" className="employee-summary-card" onClick={() => setStatus("Active")}>
          <span>Active</span>
          <strong>{activeCount}</strong>
        </button>

        <button type="button" className="employee-summary-card" onClick={() => setStatus("Onboarding")}>
          <span>Onboarding</span>
          <strong>{onboardingCount}</strong>
        </button>

        <button type="button" className="employee-summary-card" onClick={() => setStatus("Offboarding")}>
          <span>Offboarding</span>
          <strong>{offboardingCount}</strong>
        </button>

        <button type="button" className="employee-summary-card" onClick={() => setStatus("Offboarded")}>
          <span>Offboarded</span>
          <strong>{offboardedCount}</strong>
        </button>
      </div>

      {showCreateForm && (
        <form
          className="employees-panel"
          onSubmit={handleCreateEmployee}
        >
          <div className="employees-header">
            <div>
              <p className="page-eyebrow">
                {editingEmployeeId !== null
                  ? "Edit Employee"
                  : "Create Employee"}
              </p>
              <h2>
                {editingEmployeeId !== null
                  ? "Edit Employee"
                  : "Add Employee"}
              </h2>
            </div>

            <button
              type="button"
              className="table-action"
              onClick={() => {
                if (!saving) {
                  setShowCreateForm(false);
                  setSaveError("");
                }
              }}
              disabled={saving}
            >
              Cancel
            </button>
          </div>

          {saveError && (
            <div role="alert">
              {saveError}
            </div>
          )}

          <div className="employee-filters">
            <label>
              Employee Code
              <input
                required
                value={form.employeeCode}
                onChange={(event) =>
                  updateForm(
                    "employeeCode",
                    event.target.value,
                  )
                }
              />
            </label>

            {editingEmployeeId !== null && <label>
              Full Name
              <input
                required
                value={form.fullName}
                onChange={(event) =>
                  updateForm("fullName", event.target.value)
                }
              />
            </label>}

            <label>
              Email
              <input
                required
                type="email"
                value={form.email}
                onChange={(event) =>
                  updateForm("email", event.target.value)
                }
              />
            </label>

            {editingEmployeeId !== null && <label>
              Phone Number
              <input
                required
                type="tel"
                inputMode="tel"
                autoComplete="tel"
                value={form.phone}
                onChange={(event) =>
                  updateForm("phone", event.target.value)
                }
              />
            </label>}

            {editingEmployeeId !== null && <label>
              Bank Account Number
              <input
                required
                type="text"
                inputMode="numeric"
                autoComplete="off"
                value={form.accountNumber}
                onChange={(event) =>
                  updateForm("accountNumber", event.target.value)
                }
              />
            </label>}

            {editingEmployeeId === null && (
              <p className="employee-password-note">
                Enter the employee's registered email. CYOND employees must use their @cyond.com email; GORLE employees must use their personal email. A unique temporary password will be emailed.
              </p>
            )}

            {editingEmployeeId !== null && <label>
              Role
              <select
                value={form.roleType}
                onChange={(event) =>
                  updateForm(
                    "roleType",
                    event.target.value as EmployeeRole,
                  )
                }
              >
                <option value="EMPLOYEE">Employee</option>
                <option value="MANAGER">Manager</option>
                <option value="HR">HR</option>
                <option value="ADMIN">Admin</option>
              </select>
            </label>}

            <label>
              Team or department
              <input
                list="employee-team-options"
                required={editingEmployeeId !== null}
                value={form.department}
                onChange={(event) => updateForm("department", event.target.value)}
                placeholder="Select or enter a team"
              />
              <datalist id="employee-team-options">
                {TEAM_ORDER.map((team) => <option key={team} value={team} />)}
              </datalist>
            </label>

            <label>
              Choose a team
              <select
                value={["TEAM-A", "TEAM-B", "TEAM-C", "TEAM-D", "TEAM-E", "TEAM-F", "TEAM-G"].includes(form.department) ? form.department : ""}
                onChange={(event) => updateForm("department", event.target.value)}
              >
                <option value="">Select a team or enter a department above</option>
                {["A", "B", "C", "D", "E", "F", "G"].map((letter) => (
                  <option key={letter} value={`TEAM-${letter}`}>Team {letter}</option>
                ))}
              </select>
            </label>

            <label>
              Reporting manager
              <select
                value={form.reportingManagerId ?? ""}
                onChange={(event) => updateForm("reportingManagerId", event.target.value ? Number(event.target.value) : editingEmployeeId === null ? undefined : 0)}
              >
                <option value={editingEmployeeId === null ? "" : 0}>Not assigned</option>
                {employees.filter((person) =>
                  person.active && person.roleType === "MANAGER" &&
                  person.id !== editingEmployeeId && isCompanyMatch(person.companyCode, company),
                ).map((person) => (
                  <option key={person.id} value={person.id}>{person.fullName} - {person.employeeCode}</option>
                ))}
              </select>
            </label>
            <p>Assign a reporting manager to make this employee visible in that manager's team.</p>

            <label>
              Team
              <select
                value={form.team ?? ""}
                onChange={(event) =>
                  updateForm("team", event.target.value || null)
                }
              >
                <option value="">Unassigned</option>
                <option value="Team A">Team A</option>
                <option value="Team B">Team B</option>
                <option value="Team C">Team C</option>
                <option value="Team D">Team D</option>
                <option value="Team E">Team E</option>
              </select>
            </label>

            <label>
              Designation
              <input
                required
                value={form.designation}
                onChange={(event) =>
                  updateForm(
                    "designation",
                    event.target.value,
                  )
                }
              />
            </label>

            {editingEmployeeId !== null && <label>
              Joining Date
              <input
                required
                type="date"
                value={form.joiningDate}
                onChange={(event) =>
                  updateForm(
                    "joiningDate",
                    event.target.value,
                  )
                }
              />
            </label>}

            <label>
              Annual CTC
              <input
                min="0.01"
                step="0.01"
                type="number"
                value={form.annualCtc ?? ""}
                placeholder="Total yearly CTC"
                onChange={(event) =>
                  updateForm(
                    "annualCtc",
                    event.target.value ? Number(event.target.value) : undefined,
                  )
                }
              />
              <small>Yearly amount; monthly CTC is this value divided by 12. Leave blank to retain the existing salary.</small>
            </label>

            {editingEmployeeId !== null && <label>
              Active
              <input
                type="checkbox"
                checked={form.active}
                onChange={(event) =>
                  updateForm("active", event.target.checked)
                }
              />
            </label>}
          </div>

          <button
            type="submit"
            className="primary-action"
            disabled={saving}
          >
            {saving
              ? editingEmployeeId !== null
                ? "Updating..."
                : "Creating..."
              : editingEmployeeId !== null
                ? "Update Employee"
                : "Create Employee"}
          </button>
        </form>
      )}

      <div className="employees-panel employee-list-panel">
        <div className="panel-header">
          <h2>Employee list</h2>
          <p>Name, code, department, and role.</p>
        </div>
        {resetNotice && <div role="status" className="payroll-message">{resetNotice}</div>}
        <div className="employee-filters">
          <label className="employee-search">
            <span className="sr-only">Search employees</span>
            <input
              type="search"
              placeholder="Search employees..."
              value={search}
              onChange={(event) => setSearch(event.target.value)}
            />
          </label>

          <label>
            <span className="sr-only">Filter by department</span>
            <select
              value={department}
              onChange={(event) =>
                setDepartment(event.target.value)
              }
            >
              <option>All Departments</option>
              {departments.map((item) => (
                <option key={item}>{item}</option>
              ))}
            </select>
          </label>

          <label>
            <span className="sr-only">Filter by status</span>
            <select
              value={status}
              onChange={(event) => setStatus(event.target.value)}
            >
              <option>All Statuses</option>
              <option>Active</option>
              <option>Onboarding</option>
              <option>Pending Approval</option>
              <option>Offboarding</option>
              <option>Offboarded</option>
            </select>
          </label>
        </div>

        {loading && (
          <div className="employee-empty-state">
            <strong>Loading employees...</strong>
            <span>Loading employee records.</span>
          </div>
        )}

        {!loading && error && (
          <div
            className="employee-empty-state"
            role="alert"
          >
            <strong>Unable to load employees</strong>
            <span>{error}</span>
            <button
              type="button"
              className="table-action"
              onClick={() => void loadEmployees()}
            >
              Retry
            </button>
          </div>
        )}

        {!loading && !error && (
          <>
            <div className="employees-table-wrapper">
              <table className="employees-table">
                <thead>
                  <tr>
                    <th>Employee</th>
                    <th>Company</th>
                    <th>Department</th>
                    <th>Designation</th>
                    <th>Reports to</th>
                    <th>Role</th>
                    <th>Joining Date</th>
                    <th>Status</th>
                    <th>Actions</th>
                  </tr>
                </thead>

                <tbody>
                  {shownRows.map((employee) => (
                    <tr key={employee.id}>
                      <td>
                        <button
                          type="button"
                          className="employee-name-cell employee-profile-link"
                          onClick={() => navigate(`/employees/${employee.id}`)}
                        >
                          <div className="employee-avatar">
                            {initials(employee.fullName)}
                          </div>

                          <div>
                            <strong>{employee.fullName}</strong>
                            <span>{employee.employeeCode}</span>
                          </div>
                        </button>
                      </td>

                      <td><strong>{employee.companyName}</strong></td>
                      <td>{employee.department}</td>
                      <td>{employee.designation}</td>
                      <td>
                        {employees.find((manager) => manager.id === employee.reportingManagerId)?.fullName
                          ?? "—"}
                      </td>
                      <td>{roleLabel(employee.roleType)}</td>
                      <td>{formatJoined(employee.joiningDate)}</td>
                      <td>
                        <span
                          className={statusClass(
                            employee.lifecycleStatus,
                          )}
                        >
                          {statusLabel(
                            employee.lifecycleStatus,
                          )}
                        </span>
                      </td>
                      <td>
                        <div className="employee-actions">
                          <button
                            type="button"
                            className="table-action"
                            onClick={() => navigate(`/employees/${employee.id}`)}
                          >
                            View
                          </button>

                          {canEditDeleteEmployees && (
                            <>
                              <button
                                type="button"
                                className="table-action"
                                onClick={() => handleEditEmployee(employee)}
                                disabled={saving}
                              >
                                Edit
                              </button>
                              <button
                                type="button"
                                className="table-action"
                                onClick={() => void handleResetPassword(employee)}
                                disabled={saving}
                              >
                                Reset password
                              </button>

                              <button
                                type="button"
                                className="table-action"
                                onClick={() => handleDeleteEmployee(employee)}
                                disabled={saving}
                              >
                                Delete
                              </button>
                            </>
                          )}
                        </div>
                      </td>
                    </tr>
                  ))}

                  {filteredEmployees.length === 0 && (
                    <tr>
                      <td colSpan={9}>
                        <div className="employee-empty-state">
                          <strong>No employees found</strong>
                          <span>
                            Try changing your search or filter criteria.
                          </span>
                        </div>
                      </td>
                    </tr>
                  )}
                </tbody>
              </table>
            </div>

            <div className="employees-footer">
              Showing <strong>{directoryRows.length === 0 ? 0 : (safePage - 1) * pageSize + 1}</strong>
              –
              <strong>{Math.min(safePage * pageSize, directoryRows.length)}</strong> of{" "}
              <strong>{directoryRows.length}</strong>
              <button type="button" className="table-action" onClick={() => setListOpen((open) => !open)}>{listOpen ? "View less" : "View all"}</button>
              {listOpen && pageCount > 1 && (
                <>
                  {" "}
                  <button type="button" className="table-action" disabled={safePage <= 1} onClick={() => setPage(safePage - 1)}>Previous</button>
                  <button type="button" className="table-action" disabled={safePage >= pageCount} onClick={() => setPage(safePage + 1)}>Next</button>
                </>
              )}
            </div>
          </>
        )}
      </div>

      {showDeleteConfirm && employeeToDelete && (
        <div className="confirm-modal" role="dialog" aria-modal="true" aria-labelledby="delete-employee-title">
          <div className="confirm-modal-card">
            <h2 id="delete-employee-title">Delete employee</h2>
            <p>
              Delete <strong>{employeeToDelete.fullName}</strong> ({employeeToDelete.employeeCode})? Their attendance and pay records for this account are removed with them.
            </p>
            {saveError && (
              <p className="confirm-modal-error" role="alert">{saveError}</p>
            )}
            <div className="confirm-modal-actions">
              <button
                type="button"
                className="table-action"
                onClick={() => {
                  if (!saving) {
                    setShowDeleteConfirm(false);
                    setEmployeeToDelete(null);
                    setSaveError("");
                  }
                }}
                disabled={saving}
              >
                Cancel
              </button>
              <button
                type="button"
                className="primary-action"
                onClick={() => void confirmDeleteEmployee()}
                disabled={saving}
              >
                {saving ? "Deleting..." : "Delete"}
              </button>
            </div>
          </div>
        </div>
      )}
    </section>
  );
}
