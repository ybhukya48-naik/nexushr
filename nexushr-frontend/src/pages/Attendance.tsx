import { isCompanyMatch } from "../utils/company";
import { getWorkspaceCompany } from "../utils/workspace";
import { useEffect, useState } from "react";
import {
  getCurrentEmployee,
  getEmployees,
  type EmployeeResponse,
} from "../api";


import * as attendance from "../attendance";
function normalizeAttendanceDate(value?: string) {
  return String(value ?? "").trim().slice(0, 10);
}

export function HoursTotals({ records, now }: { records: attendance.AttendanceRecord[]; now: Date }) {
  const month = `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, "0")}`;
  const today = `${month}-${String(now.getDate()).padStart(2, "0")}`;
  const todayRow = records.find((row) => String(row.attendanceDate ?? "").slice(0, 10) === today);
  const inMonth = (row: attendance.AttendanceRecord) => {
    const date = String(row.attendanceDate ?? "").slice(0, 10);
    return date >= `${month}-01` && date <= today;
  };
  const monthRows = records.filter(inMonth);
  const monthSeconds = monthRows.reduce((sum, row) => sum + attendance.dayCountedSeconds(row, now), 0);
  const monthExtra = monthRows.reduce((sum, row) => sum + attendance.dayExtraSeconds(row, now), 0);
  const historySeconds = records.reduce((sum, row) => sum + attendance.dayCountedSeconds(row, now), 0);
  const historyExtra = records.reduce((sum, row) => sum + attendance.dayExtraSeconds(row, now), 0);
  const todayExtra = attendance.dayExtraSeconds(todayRow, now);
  return (
    <div className="hours-totals">
      <article>
        <span>Today working hours</span>
        <strong>{attendance.formatHoursSeconds(attendance.dayCountedSeconds(todayRow, now))}</strong>
        <em>Active work plus actual lunch (up to 60 minutes), capped at 9 paid hours per day.</em>
      </article>
      <article>
        <span>Month working hours</span>
        <strong>{attendance.formatHoursSeconds(monthSeconds)}</strong>
        <em>1st through today; actual lunch is included, with a 9-hour daily cap.</em>
      </article>
      <article>
        <span>History total working hours</span>
        <strong>{attendance.formatHoursSeconds(historySeconds)}</strong>
        <em>Every recorded day; actual lunch is included, with a 9-hour daily cap.</em>
      </article>
      <article className="hours-extra">
        <span>Extra working hours</span>
        <strong>{attendance.formatHoursSeconds(todayExtra)}</strong>
        <em>Today. Separate from regular working hours.</em>
        <em>Month {attendance.formatHoursSeconds(monthExtra)}</em>
        <em>History {attendance.formatHoursSeconds(historyExtra)}</em>
      </article>
    </div>
  );
}

export default function Attendance() {
  const getLocalDate = () => {
    const now = new Date();
    const offset = now.getTimezoneOffset();
    return new Date(now.getTime() - offset * 60000)
      .toISOString()
      .slice(0, 10);
  };

  const [date, setDate] = useState(getLocalDate());
  const [records, setRecords] = useState<attendance.AttendanceRecord[]>([]);
  const [metrics, setMetrics] = useState<attendance.AttendanceMetrics | null>(null);
  const [employees, setEmployees] = useState<EmployeeResponse[]>([]);
  const [selfEmployee, setSelfEmployee] = useState<EmployeeResponse | null>(null);
  const [selectedCompany, setSelectedCompany] = useState<string>(
    () => getWorkspaceCompany() ?? "CYOND",
  );
  useEffect(() => {
    const sync = () => setSelectedCompany(getWorkspaceCompany() ?? "CYOND");
    window.addEventListener("nexushr-company", sync);
    return () => window.removeEventListener("nexushr-company", sync);
  }, []);
  const [selectedEmployee, setSelectedEmployee] = useState("");
  const [message, setMessage] = useState("");
  const [error, setError] = useState("");
  const [loading, setLoading] = useState(false);
  const [currentTime, setCurrentTime] = useState(() => new Date());
  const [rowFilter, setRowFilter] = useState("All");
  const [attendanceLoaded, setAttendanceLoaded] = useState(false);
  const [selfie, setSelfie] = useState<File | null>(null);
  const [history, setHistory] = useState<attendance.AttendanceRecord[]>(() => {
    const role = (localStorage.getItem("nexushr_role") ?? "").trim().toUpperCase();
    if (["ADMIN", "HR", "MANAGER", "SUPER_ADMIN"].includes(role)) {
      return [];
    }
    return attendance.readMyAttendanceCache();
  });
  const [audit, setAudit] = useState<attendance.AttendanceAuditEntry[]>([]);
  const [selectedSummaryCard, setSelectedSummaryCard] = useState("");
  const [summaryHistory, setSummaryHistory] = useState<attendance.AttendanceRecord[]>([]);
  const [summaryLeaves, setSummaryLeaves] = useState<attendance.LeaveRequest[]>([]);
  const [summaryLoading, setSummaryLoading] = useState(false);
  const [summaryError, setSummaryError] = useState("");
  const currentUsername = (
    localStorage.getItem("nexushr_user") ?? ""
  ).trim().toLowerCase();

  const currentRole = (
    localStorage.getItem("nexushr_role") ?? ""
  ).trim().toUpperCase();

  const today = getLocalDate();

  const currentEmployee = selfEmployee ?? employees.find((employee) => {
    const username = currentUsername;
    const identityMatches =
      employee.employeeCode?.trim().toLowerCase() === username ||
      employee.email?.trim().toLowerCase() === username ||
      employee.fullName?.trim().toLowerCase() === username;
    return Boolean(employee.active) && identityMatches;
  });

  // Management users must explicitly select an employee before using
  // Check In / Check Out. "All employees" remains a view-only filter.
  const isManagementRole = ["ADMIN", "HR", "SUPER_ADMIN"].includes(currentRole);
  const hideAttendanceFlags = ["HR", "SUPER_ADMIN"].includes(currentRole);
  const canPunch = ["EMPLOYEE", "MANAGER", "HR", "ADMIN"].includes(currentRole);
  const siteVisitor = Boolean(currentEmployee?.siteVisitor);
  const officePunchAllowed = attendance.isWindowsComputer() || siteVisitor;
  const historyEmployeeId = isManagementRole
    ? selectedEmployee
    : (currentEmployee ? String(currentEmployee.id) : "");

  useEffect(() => {
    if (!isManagementRole) {
      return;
    }
    if (!historyEmployeeId) {
      setHistory([]);
      setAudit([]);
      return;
    }
    const id = Number(historyEmployeeId);
    void attendance.getEmployeeAttendance(id).then(setHistory).catch(() => setHistory([]));
    void attendance.getAttendanceAudit(id).then(setAudit).catch(() => setAudit([]));
  }, [historyEmployeeId, message, isManagementRole]);

  const historyPerson = employees.find(
    (employee) => String(employee.id) === String(historyEmployeeId),
  );

  const companyEmployees = employees.filter(
    (employee) =>
      employee.active === true &&
      (selectedCompany === "All Companies" ||
        isCompanyMatch(employee.companyCode, selectedCompany)),
  );

  const companyRecords = records.filter(
    (record) =>
      selectedCompany === "All Companies" ||
      isCompanyMatch(record.employee.companyCode, selectedCompany),
  );

  // Punch actions always apply to the authenticated user's own account.
  // Management employee selection remains a view-only filter.
  const actionEmployee = currentEmployee;

  // Check In / Check Out are today-only operations, so their button state
  // must always come from today's attendance record.
  const actionEmployeeRecord =
    actionEmployee && date === today
      ? records.find(
          (record) =>
            normalizeAttendanceDate(record.attendanceDate) === normalizeAttendanceDate(today) &&
            String(record.employee.id) === String(actionEmployee.id),
        )
      : undefined;

  const isToday = date === today;
  const sessionOpen = Boolean(
    actionEmployeeRecord?.checkInTime && !actionEmployeeRecord?.checkOutTime,
  );
  const canResume = Boolean(actionEmployeeRecord?.checkOutTime);
  const onLunch = Boolean(actionEmployeeRecord?.lunchStartedAt) ||
    attendance.isLunchBreak(actionEmployeeRecord, currentTime);
  const dayFull =
    attendance.dayCountedSeconds(actionEmployeeRecord, currentTime) >= attendance.DAY_PRESENCE_MINUTES * 60;



  const attendanceRows = companyEmployees
    .filter((employee) => employee.active === true)
    .filter(
      (employee) =>
        !selectedEmployee ||
        String(employee.id) === String(selectedEmployee),
    )
    .map((employee) => ({
      employee,
      record: companyRecords.find(
        (record) => String(record.employee.id) === String(employee.id),
      ),
    }));

  const visibleRows = attendanceRows.filter(({ record }) => {
    if (rowFilter === "Present") {
      return Boolean(record?.checkInTime);
    }
    if (rowFilter === "Late") {
      return (record?.lateArrivalMinutes ?? 0) > 0;
    }
    if (rowFilter === "No check-in") {
      return !record?.checkInTime;
    }
    return true;
  });


  function calculateFallbackMetrics(
    attendanceRecords: attendance.AttendanceRecord[],
  ): attendance.AttendanceMetrics {
    return {
      date,
      totalEmployees: employees.filter((employee) => employee.active === true).length,
      present: attendanceRecords.filter((record) => Boolean(record.checkInTime)).length,
      checkedOut: attendanceRecords.filter(
        (record) => Boolean(record.checkOutTime),
      ).length,
      late: attendanceRecords.filter(
        (record) => record.lateArrivalMinutes > 0,
      ).length,
      overtime: attendanceRecords.filter(
        (record) => record.overtimeMinutes > 0,
      ).length,
      workMinutes: attendanceRecords.reduce(
        (total, record) => total + (record.workMinutes || 0),
        0,
      ),
      overtimeMinutes: attendanceRecords.reduce(
        (total, record) => total + (record.overtimeMinutes || 0),
        0,
      ),
    };
  }

  async function load(options?: { keepMessage?: boolean }) {
    setLoading(true);
    setError("");
    if (!options?.keepMessage) {
      setMessage("");
    }
    setAttendanceLoaded(false);
    setSelfEmployee(null);

    try {
      const isManagementRole = ["ADMIN", "SUPER_ADMIN", "HR"].includes(
        currentRole,
      );

      if (!isManagementRole) {
        // Employee self-service:
        // resolve the authenticated employee through /employees/me,
        // then load only that employee's attendance records.
        const me = await getCurrentEmployee();
        setSelfEmployee(me);

        const employeeRecords = await attendance.getEmployeeAttendance(me.id);
        attendance.writeDashboardSnapshot(me, employeeRecords);
        setHistory(employeeRecords);

        console.log("[Attendance DEBUG] employee:", me.id, me.employeeCode);
        console.log("[Attendance DEBUG] today:", today);
        console.log("[Attendance DEBUG] selected date:", date);
        console.log("[Attendance DEBUG] employee records:", employeeRecords);

        const recordsForDate = employeeRecords.filter(
          (record) => normalizeAttendanceDate(record.attendanceDate) === normalizeAttendanceDate(date),
        );

        setEmployees([me]);
        setSelectedCompany(me.companyCode || "CYOND");
        setSelectedEmployee(String(me.id));
        setRecords(recordsForDate);
        setAttendanceLoaded(true);

        const employeeMetrics: attendance.AttendanceMetrics = {
          date,
          totalEmployees: 1,
          present: recordsForDate.filter((record) => Boolean(record.checkInTime)).length,
          checkedOut: recordsForDate.filter(
            (record) => Boolean(record.checkOutTime),
          ).length,
          late: recordsForDate.filter(
            (record) => record.lateArrivalMinutes > 0,
          ).length,
          overtime: recordsForDate.filter(
            (record) => record.overtimeMinutes > 0,
          ).length,
          workMinutes: recordsForDate.reduce(
            (total, record) => total + (record.workMinutes || 0),
            0,
          ),
          overtimeMinutes: recordsForDate.reduce(
            (total, record) => total + (record.overtimeMinutes || 0),
            0,
          ),
        };

        setMetrics(employeeMetrics);
        return;
      }

      // Management workflow remains unchanged.
      const [recordsResult, metricsResult, employeesResult, selfResult] =
        await Promise.allSettled([
          attendance.getAttendanceByDate(date),
          attendance.getAttendanceMetrics(date),
          getEmployees(),
          getCurrentEmployee(),
        ]);

      let recordsData: attendance.AttendanceRecord[] = [];
      let employeesData: EmployeeResponse[] = [];
      let metricsData: attendance.AttendanceMetrics | null = null;

      if (recordsResult.status === "fulfilled") {
        recordsData = recordsResult.value;
        setRecords(recordsData);
        setAttendanceLoaded(true);
      } else {
        setRecords([]);
      }

      if (employeesResult.status === "fulfilled") {
        employeesData = employeesResult.value;
      }

      if (selfResult.status === "fulfilled") {
        const selfEmployee = selfResult.value;
        setSelfEmployee(selfEmployee);

        if (!employeesData.some(
          (employee) => String(employee.id) === String(selfEmployee.id)
        )) {
          employeesData = [...employeesData, selfEmployee];
        }

        try {
          const selfRecords = await attendance.getEmployeeAttendance(selfEmployee.id);
          const ownDateRecord = selfRecords.find(
            (record) =>
              normalizeAttendanceDate(record.attendanceDate) === normalizeAttendanceDate(date)
          );

          if (
            ownDateRecord &&
            !recordsData.some(
              (record) =>
                String(record.employee.id) === String(selfEmployee.id) &&
                normalizeAttendanceDate(record.attendanceDate) === normalizeAttendanceDate(date)
            )
          ) {
            recordsData = [...recordsData, ownDateRecord];
          }
        } catch (selfAttendanceError) {
          console.warn("Could not load own attendance action state.", selfAttendanceError);
        }
      }

      setEmployees(employeesData);
      if (recordsResult.status === "fulfilled") {
        setRecords(recordsData);
      }

      if (metricsResult.status === "fulfilled") {
        metricsData = metricsResult.value;
        setMetrics(metricsData);
      } else {
        const availableEmployees =
          employeesData.length > 0 ? employeesData : employees;

        setMetrics({
          ...calculateFallbackMetrics(recordsData),
          totalEmployees: availableEmployees.length,
        });
      }

      const failures: string[] = [];

      if (recordsResult.status === "rejected") {
        failures.push("attendance records");
      }

      if (metricsResult.status === "rejected") {
        console.warn("Attendance metrics unavailable; using record totals.");
      }

      if (employeesResult.status === "rejected") {
        failures.push("employee directory");
      }

      if (failures.length > 0) {
        setError(
          `Some attendance information could not be loaded: ${failures.join(
            ", ",
          )}.`,
        );
      }

      if (metricsData) {
        setMetrics(metricsData);
      }
    } catch (err) {
      console.error(err);
      setError(
        err instanceof Error
          ? err.message
          : "Unable to load attendance information right now.",
      );
    } finally {
      setLoading(false);
    }
  }

  useEffect(() => {
    void load();
  }, [date]);

  // Keep the attendance duration live while an employee is checked in.
  useEffect(() => {
    const hasOpenAttendance = records.some(
      (record) =>
        Boolean(record.checkInTime) &&
        !record.checkOutTime &&
        normalizeAttendanceDate(record.attendanceDate) === normalizeAttendanceDate(today),
    );

    if (!hasOpenAttendance) {
      return;
    }

    const timer = window.setInterval(() => {
      setCurrentTime(new Date());
    }, 1000);

    return () => window.clearInterval(timer);
  }, [records, today]);

  async function runAction(
    action: () => Promise<attendance.AttendanceRecord>,
    success: string,
  ) {
    setMessage("");
    setError("");

    if (!attendanceLoaded) {
      setError(
        "Attendance records are still loading. Please refresh and try again.",
      );
      return;
    }

    try {
      const saved = await action();
      const exactTime = formatTime(
        saved.checkOutTime || saved.sessionStartedAt || saved.checkInTime,
      );
      setRecords((current) => {
        const savedDate = normalizeAttendanceDate(saved.attendanceDate);
        const savedEmployeeId = String(saved.employee?.id ?? "");
        const rest = current.filter(
          (record) =>
            String(record.employee.id) !== savedEmployeeId ||
            normalizeAttendanceDate(record.attendanceDate) !== savedDate,
        );
        return [saved, ...rest];
      });
      setMessage(`${success.replace(/\.$/, "")} at ${exactTime}.`);
      setSelfie(null);
      await load({ keepMessage: true });
    } catch (err) {
      console.error(err);
      setError(
        err instanceof Error
          ? err.message.replace(/^Attendance API failed:\s*/i, "")
          : "Attendance action could not be completed.",
      );
    }
  }

  const visibleRecords = companyRecords.filter(
    (record) =>
      !selectedEmployee ||
      String(record.employee.id) === selectedEmployee,
  );

  const summaryEmployees = isManagementRole
    ? (selectedEmployee
        ? companyEmployees.filter((employee) => String(employee.id) === selectedEmployee)
        : companyEmployees)
    : (currentEmployee ? [currentEmployee] : []);

  const summaryRecords = isManagementRole
    ? (selectedEmployee ? visibleRecords : companyRecords)
    : companyRecords.filter(
        (row) => Number(row.employee?.id) === Number(currentEmployee?.id),
      );

  const approvedFullDayLeave = (
    employeeId: number,
    day: string,
    leaves: attendance.LeaveRequest[],
  ) => leaves.some((leave) =>
    Number(leave.employee?.id) === employeeId &&
    leave.status === "APPROVED" &&
    !leave.halfDay &&
    normalizeAttendanceDate(leave.startDate) <= day &&
    normalizeAttendanceDate(leave.endDate) >= day
  );

  const isNonWorkingDay = (record?: attendance.AttendanceRecord) =>
    record?.attendanceStatus === "HOLIDAY" ||
    record?.attendanceStatus === "WEEK_OFF";

  const absentCount = summaryEmployees.filter((employee) => {
    const row = summaryRecords.find(
      (item) => Number(item.employee?.id) === Number(employee.id),
    );

    if (row?.checkInTime || isNonWorkingDay(row)) {
      return false;
    }

    return !approvedFullDayLeave(Number(employee.id), date, summaryLeaves);
  }).length;

  const summaryCards = [
    {
      key: "Present",
      label: "Present",
      count: summaryRecords.filter((row) => Boolean(row.checkInTime)).length,
    },
    { key: "Absent", label: "Absent", count: absentCount },
    {
      key: "Late",
      label: "Late",
      count: summaryRecords.filter(
        (row) => Boolean(row.checkInTime) && row.lateArrivalMinutes > 0,
      ).length,
    },
    {
      key: "Missing out",
      label: "Missing out",
      count: summaryRecords.filter(
        (row) => Boolean(row.checkInTime) && !row.checkOutTime,
      ).length,
    },
    {
      key: "On site",
      label: "On site",
      count: summaryRecords.filter(
        (row) => Boolean(row.checkInTime) && Boolean(row.employee?.siteVisitor),
      ).length,
    },
    {
      key: "Checked out",
      label: "Checked out",
      count: summaryRecords.filter((row) => Boolean(row.checkOutTime)).length,
    },
  ];

  async function openSummaryCard(cardKey: string) {
    setSelectedSummaryCard(cardKey);
    setSummaryLoading(true);
    setSummaryError("");
    setSummaryHistory([]);

    try {
      const end = new Date(`${date}T00:00:00`);
      const start = new Date(end);
      start.setDate(start.getDate() - 30);

      const toDateKey = (value: Date) => {
        const year = value.getFullYear();
        const month = String(value.getMonth() + 1).padStart(2, "0");
        const day = String(value.getDate()).padStart(2, "0");
        return `${year}-${month}-${day}`;
      };

      const from = toDateKey(start);

      const [rows, leaves] = await Promise.all([
        isManagementRole
          ? attendance.getAttendanceRange(from, date)
          : currentEmployee
            ? attendance.getEmployeeAttendance(currentEmployee.id)
            : Promise.resolve([] as attendance.AttendanceRecord[]),
        attendance.getLeaves(!isManagementRole),
      ]);

      const companyRows = rows.filter((row) =>
        selectedCompany === "All Companies" ||
        isCompanyMatch(row.employee?.companyCode, selectedCompany)
      );

      const employeeRows = isManagementRole
        ? (selectedEmployee
            ? companyRows.filter(
                (row) => String(row.employee?.id) === selectedEmployee,
              )
            : companyRows)
        : companyRows.filter(
            (row) => Number(row.employee?.id) === Number(currentEmployee?.id),
          );

      setSummaryHistory(employeeRows);
      setSummaryLeaves(Array.isArray(leaves) ? leaves : []);
    } catch (err) {
      setSummaryError(
        err instanceof Error
          ? err.message
          : "Unable to load attendance history for this summary.",
      );
    } finally {
      setSummaryLoading(false);
    }
  }

  const filteredSummaryHistory = summaryHistory.filter((row) => {
    const day = normalizeAttendanceDate(row.attendanceDate);
    const hasCheckIn = Boolean(row.checkInTime);
    const hasCheckOut = Boolean(row.checkOutTime);
    const approvedLeave = approvedFullDayLeave(
      Number(row.employee?.id),
      day,
      summaryLeaves,
    );

    switch (selectedSummaryCard) {
      case "Present":
        return hasCheckIn;
      case "Absent":
        return !hasCheckIn && !isNonWorkingDay(row) && !approvedLeave;
      case "Late":
        return hasCheckIn && row.lateArrivalMinutes > 0;
      case "Missing out":
        return hasCheckIn && !hasCheckOut;
      case "On site":
        return hasCheckIn && Boolean(row.employee?.siteVisitor);
      case "Checked out":
        return hasCheckOut;
      default:
        return false;
    }
  });

  const summaryDayCount = new Set(
    filteredSummaryHistory.map(
      (row) => normalizeAttendanceDate(row.attendanceDate),
    ),
  ).size;

  function formatTime(value?: string) {
    if (!value) {
      return "-";
    }

    const match = String(value).match(/(\d{2}):(\d{2}):(\d{2})/);
    if (!match) {
      return value;
    }

    return `${match[1]}:${match[2]}:${match[3]}`;
  }

  function formatDate(value: string) {
    const parsed = new Date(`${value}T00:00:00`);

    if (Number.isNaN(parsed.getTime())) {
      return value;
    }

    return parsed.toLocaleDateString("en-IN", {
      day: "2-digit",
      month: "short",
      year: "numeric",
    });
  }


  function formatAsHours(totalMinutes: number) {
    const safe = Math.max(0, Math.round(totalMinutes));
    const hours = Math.floor(safe / 60);
    const minutes = safe % 60;
    if (minutes === 0) {
      return `${hours}h`;
    }
    return `${hours}h ${minutes}m`;
  }

  function workAndBreak(record?: attendance.AttendanceRecord) {
    if (!record?.checkInTime) {
      return { work: "-", breakTime: "-" };
    }

    return {
      work: formatAsHours(attendance.clockedWorkMinutes(record, currentTime)),
      breakTime: formatAsHours(attendance.lunchCountedMinutes(record, currentTime)),
    };
  }
  return (
    <>
      <div className="page-heading attendance-heading">
        <div>
          <p className="eyebrow">{isManagementRole ? "Attendance" : "My Attendance"}</p>
          <h2>{isManagementRole ? "Attendance" : "My Attendance"}</h2>
          <p>
            {canPunch
              ? "Check in when you arrive. Check out does not start lunch. Click Start lunch yourself, then End lunch when you are back. After 9 hours, extra hours show. Desktop idle over 30 minutes checks you out."
              : "Company attendance. Check in, check out, and Start lunch stay on each person's own Home."}
          </p>
        </div>

        {canPunch && (
        <div className="attendance-actions">
          {!officePunchAllowed && (
            <p>Check in and check out work on a Windows or Mac computer. A phone cannot punch. Signing out of the site does not check you out.</p>
          )}
          {siteVisitor && (
            <label className="secondary-button">
              Site selfie
              <input
                type="file"
                accept="image/*"
                capture="user"
                style={{ display: "block", marginTop: 8 }}
                onChange={(event) => setSelfie(event.target.files?.[0] ?? null)}
              />
            </label>
          )}
          <button
            className="secondary-button"
            onClick={() =>
              void runAction(
                () => siteVisitor
                  ? attendance.siteCheckIn(selfie as File)
                  : attendance.officeCheckIn(),
                "Check-in completed successfully.",
              )
            }
            disabled={
              !officePunchAllowed ||
              loading ||
              !attendanceLoaded ||
              !isToday ||
              !actionEmployee ||
              sessionOpen ||
              (siteVisitor && !selfie)
            }
            title={
              sessionOpen
                ? "Already checked in. Check out before checking in again."
                : siteVisitor && !selfie
                  ? "Site visitors add a selfie, then check in."
                  : canResume
                    ? "Check in again to resume working time."
                    : undefined
            }
          >
            {loading
              ? "Checking..."
              : sessionOpen
                ? `Checked in ${formatTime(actionEmployeeRecord?.checkInTime)}`
                : canResume
                  ? "Check in again"
                  : "Check in"}
          </button>

          <button
            className="primary-button"
            onClick={() =>
              void runAction(
                () => siteVisitor
                  ? attendance.siteCheckOut(selfie as File)
                  : attendance.checkOut(),
                "Check-out completed successfully.",

              )
            }
            disabled={
              !officePunchAllowed ||
              loading ||
              !attendanceLoaded ||
              !isToday ||
              !actionEmployee ||
              !sessionOpen ||
              Boolean(actionEmployeeRecord?.lunchStartedAt) ||
              (siteVisitor && !selfie)
            }
            title={
              !officePunchAllowed
                ? "Check-out works on a Windows or Mac computer. A phone cannot punch."
                : !isToday
                ? "Check-out is available only for today."
                : !sessionOpen
                  ? "Check in before checking out."
                  : actionEmployeeRecord?.lunchStartedAt
                    ? "End lunch before checking out."
                  : siteVisitor && !selfie
                    ? "Site visitors take a selfie, then check out."
                    : undefined
            }
          >
            {loading
              ? "Checking..."
              : sessionOpen
                ? "Check out"
                : actionEmployeeRecord?.checkOutTime
                  ? `Checked out ${formatTime(actionEmployeeRecord.checkOutTime)}`
                  : "Check out"}
          </button>

          <button
            className="secondary-button"
            onClick={() =>
              void runAction(
                () => attendance.startLunch(),
                "Lunch started. Working hours are paused.",
              )
            }
            disabled={
              !officePunchAllowed ||
              loading ||
              !attendanceLoaded ||
              !isToday ||
              !actionEmployee ||
              !sessionOpen ||
              onLunch ||
              dayFull ||
              siteVisitor
            }
            title={
              !officePunchAllowed
                ? "Lunch works on a Windows or Mac computer. A phone cannot punch."
                : !actionEmployee
                ? "Select an employee, then check out for lunch."
                : dayFull
                  ? "Working hours are complete. Check out to keep extra hours. Lunch does not start."
                : !sessionOpen
                  ? "Check in first."
                  : "Start lunch to pause working hours."
            }
          >
            Start lunch
          </button>

          <button
            className="secondary-button"
            onClick={() =>
              void runAction(
                () => attendance.endLunch(),
                "Lunch ended. Working hours continue.",
              )
            }
            disabled={
              !officePunchAllowed ||
              loading ||
              !attendanceLoaded ||
              !isToday ||
              !actionEmployee ||
              !onLunch ||
              siteVisitor
            }
            title={
              !actionEmployee
                ? "Select an employee, then check in after lunch."
                : !onLunch
                  ? "Start lunch first."
                  : "End lunch to resume working hours."
            }
          >
            End lunch
          </button>
        </div>
        )}
      </div>

      <section className="panel attendance-toolbar-panel">
        <div className="attendance-toolbar-header">
          <div>
            <p className="eyebrow">Today</p>
            <h3>Find a day</h3>
            <p>Choose a date and employee.</p>
          </div>

          <button
            className="secondary-button attendance-refresh"
            onClick={() => void load()}
            disabled={loading}
          >
            {loading ? "Loading..." : "Refresh"}
          </button>
        </div>

        <div className="attendance-toolbar">
          <label>
            <span>Date</span>
            <input
              type="date"
              value={date}
              onChange={(event) => setDate(event.target.value)}
            />
          </label>

          <label>
            <span>Employee</span>
            <select
              value={selectedEmployee}
              onChange={(event) => setSelectedEmployee(event.target.value)}
              disabled={!isManagementRole}
            >
              {isManagementRole && (
                <option value="">All employees</option>
              )}

              {companyEmployees.map((employee) => (
                <option key={employee.id} value={employee.id}>
                  {employee.fullName} - {employee.employeeCode}
                </option>
              ))}
            </select>
          </label>

          <label>
            <span>Status</span>
            <select value={rowFilter} onChange={(event) => setRowFilter(event.target.value)}>
              <option>All</option>
              <option>Present</option>
              <option>Late</option>
              <option>No check-in</option>
            </select>
          </label>

          <div className="attendance-selected-date">
            <span>Viewing</span>
            <strong>{formatDate(date)}</strong>
          </div>
        </div>
      </section>

      {message && (
        <div className="attendance-notice attendance-notice-success">
          <strong></strong>
          <span>{message}</span>
        </div>
      )}

      {error && (
        <div className="attendance-notice attendance-notice-warning">
          <strong>!</strong>
          <span>{error}</span>
        </div>
      )}

      {canPunch && isToday && (
        <div className="ux-clock">
          <div>
            <span>{formatDate(date)} - General shift 9:30-6:30 - {onLunch ? "On lunch" : sessionOpen ? "Checked in" : canResume ? "Checked out" : "Not checked in"}</span>
            <strong>
              {String(Math.floor((actionEmployeeRecord ? attendance.clockedWorkMinutes(actionEmployeeRecord, currentTime) : 0) / 60)).padStart(2, "0")}
              :
              {String((actionEmployeeRecord ? attendance.clockedWorkMinutes(actionEmployeeRecord, currentTime) : 0) % 60).padStart(2, "0")}
            </strong>
            <em>{actionEmployeeRecord?.attendanceStatus === "IDLE"
              ? "Checked out because the desktop was idle. Check in again to continue."
              : onLunch
                ? "Lunch timer is running. End lunch when you are back."
                : (actionEmployeeRecord ? attendance.dayExtraMinutes(actionEmployeeRecord, currentTime) : 0) > 0
                  ? `Extra ${formatAsHours(attendance.dayExtraMinutes(actionEmployeeRecord, currentTime))} is not counted in the 9 hour day.`
                  : sessionOpen
                    ? (dayFull
                      ? "9 hours are complete. Extra hours show until you check out."
                      : "A day is 9 hours. Click Start lunch to pause working hours.")
                    : actionEmployeeRecord?.checkOutTime
                      ? (dayFull
                        ? "Checked out. Working hours are complete."
                        : "Checked out. Start lunch only when you need a lunch break.")
                      : "Check in to start the day."}</em>
          </div>
        </div>
      )}

      {metrics && (
        <div className="ux-balances">
          {summaryCards.map((card) => (
            <button
              type="button"
              key={card.key}
              onClick={() => void openSummaryCard(card.key)}
              aria-pressed={selectedSummaryCard === card.key}
              title={`View date-wise ${card.label.toLowerCase()} attendance`}
              style={{
                cursor: "pointer",
                textAlign: "left",
                font: "inherit",
                background: "transparent",
                color: "inherit",
                border: selectedSummaryCard === card.key
                  ? "2px solid var(--accent, currentColor)"
                  : undefined,
              }}
            >
              <span>{card.label}</span>
              <strong>{card.count.toLocaleString()}</strong>
            </button>
          ))}
        </div>
      )}

      {selectedSummaryCard && (
        <section className="panel">
          <div className="panel-header">
            <div>
              <p className="eyebrow">Attendance details - Last 31 days</p>
              <h3>{selectedSummaryCard} attendance</h3>
              <p>
                Selected date: {formatDate(date)} -
                {" "}Current count: {
                  summaryCards.find((card) => card.key === selectedSummaryCard)?.count ?? 0
                } -
                {" "}History entries: {filteredSummaryHistory.length} -
                {" "}Days with matching entries: {summaryDayCount}
              </p>
            </div>
            <button
              type="button"
              className="panel-link"
              onClick={() => {
                setSelectedSummaryCard("");
                setSummaryHistory([]);
                setSummaryError("");
              }}
            >
              Close
            </button>
          </div>

          {summaryLoading && <p>Loading date-wise attendance...</p>}
          {summaryError && <p role="alert">{summaryError}</p>}

          {!summaryLoading && !summaryError && (
            <div className="employees-table-wrap">
              <table className="employees-table">
                <thead>
                  <tr>
                    <th>Date</th>
                    <th>Employee</th>
                    <th>Company</th>
                    <th>Check in</th>
                    <th>Check out</th>
                    <th>Status</th>
                  </tr>
                </thead>
                <tbody>
                  {filteredSummaryHistory
                    .slice()
                    .sort((a, b) =>
                      normalizeAttendanceDate(b.attendanceDate).localeCompare(
                        normalizeAttendanceDate(a.attendanceDate),
                      ),
                    )
                    .map((row) => (
                      <tr key={`${row.employee?.id}-${normalizeAttendanceDate(row.attendanceDate)}-${row.id}`}>
                        <td>{formatDate(normalizeAttendanceDate(row.attendanceDate))}</td>
                        <td>{row.employee?.fullName ?? "-"}</td>
                        <td>{row.employee?.companyCode ?? "-"}</td>
                        <td>{formatTime(row.checkInTime)}</td>
                        <td>{formatTime(row.checkOutTime)}</td>
                        <td>
                          {row.checkInTime
                            ? row.checkOutTime
                              ? "Checked out"
                              : "Missing checkout"
                            : approvedFullDayLeave(
                                Number(row.employee?.id),
                                normalizeAttendanceDate(row.attendanceDate),
                                summaryLeaves,
                              )
                              ? "Approved leave"
                              : row.attendanceStatus === "HOLIDAY"
                                ? "Holiday"
                                : row.attendanceStatus === "WEEK_OFF"
                                  ? "Week off"
                                  : "No check-in"}
                        </td>
                      </tr>
                    ))}
                  {filteredSummaryHistory.length === 0 && (
                    <tr>
                      <td colSpan={6}>
                        No matching attendance history found for this card.
                      </td>
                    </tr>
                  )}
                </tbody>
              </table>
            </div>
          )}
        </section>
      )}

      <section className="panel attendance-records-panel">
        <div className="panel-header attendance-records-header">
          <div>
            <p className="eyebrow">Today</p>
            <h3>Who is in today</h3>
            <p>
              {loading
                ? "Loading attendance activity..."
                : `${attendanceRows.length} employee${
                    attendanceRows.length === 1 ? "" : "s"
                  } for ${formatDate(date)}`}
            </p>
          </div>

          <button
            type="button"
            className="panel-link"
            onClick={() => {
              const lines = ["Employee,Code,Date,Check in,Check out,Work,Late"];
              for (const { employee, record } of visibleRows) {
                const cells = [
                  employee.fullName,
                  employee.employeeCode,
                  date,
                  record?.checkInTime ?? "",
                  record?.checkOutTime ?? "",
                  record ? workAndBreak(record).work : "",
                  record?.checkInTime
                    ? (record.lateArrivalMinutes > 0 ? formatAsHours(record.lateArrivalMinutes) : "On time")
                    : record?.attendanceStatus === "LEAVE" ? "Leave"
                    : record?.attendanceStatus === "WEEK_OFF" ? "Week Off"
                    : record?.attendanceStatus === "HOLIDAY" ? "Holiday"
                    : record?.attendanceStatus === "INACTIVE" ? "Inactive"
                    : "No check-in",
                ].map((value) => `"${String(value).replaceAll("\"", "\"\"")}"`);
                lines.push(cells.join(","));
              }
              const url = URL.createObjectURL(new Blob([lines.join("\n")], { type: "text/csv" }));
              const link = document.createElement("a");
              link.href = url;
              link.download = `attendance-${date}.csv`;
              link.click();
              URL.revokeObjectURL(url);
            }}
          >
            Export
          </button>
          {selectedEmployee && (
            <button
              className="panel-link"
              onClick={() => setSelectedEmployee("")}
            >
              View all
            </button>
          )}
        </div>

        <div className="employees-table-wrap attendance-table-wrap">
          <table className="employees-table attendance-table">
            <thead>
              <tr>
                <th>Employee</th>
                <th>Date</th>
                <th>Check in</th>
                <th>Check out</th>
                <th>Work Hours</th>
                <th>Lunch Hours</th>
                <th>Late</th>
                <th>Overtime</th>
              </tr>
            </thead>

            <tbody>
  {visibleRows.map(({ employee, record }) => (
    <tr key={employee.id}>
      <td>
        <div className="attendance-employee-cell">
          {isManagementRole ? (
            <button
              type="button"
              className="panel-link"
              onClick={() => setSelectedEmployee(String(employee.id))}
            >
              <strong>{employee.fullName}</strong>
            </button>
          ) : (
            <strong>{employee.fullName}</strong>
          )}
          <span>{employee.employeeCode}</span>
          {record?.lateWarning && <span className="attendance-inactive">Late</span>}
          {!hideAttendanceFlags && (
            <>
              {record?.yellowFlag && <span className="attendance-inactive">Yellow</span>}
              {record?.redFlag && <span className="attendance-inactive">Red</span>}
              {record?.blueFlag && <span className="attendance-inactive">Blue</span>}
            </>
          )}
          {record?.selfieCaptured && <span className="attendance-inactive">Selfie</span>}
        </div>
      </td>

      <td>{formatDate(date)}</td>

      <td>
        {record?.checkInTime ? (
          <span className="attendance-time">{formatTime(record.checkInTime)}</span>
        ) : (
          "-"
        )}
      </td>

      <td>
        {record?.checkOutTime ? (
          <span className="attendance-time">{formatTime(record.checkOutTime)}</span>
        ) : record?.checkInTime ? (
          <span className="attendance-time">Still in</span>
        ) : (
          "-"
        )}
      </td>

      <td>
        {record?.checkInTime ? (
          <span className="attendance-work-duration">{workAndBreak(record).work}</span>
        ) : (
          "-"
        )}
      </td>

      <td>
        {record ? workAndBreak(record).breakTime : "-"}
      </td>

      <td>
        {record?.checkInTime ? (
          <span
            className={
              record.lateArrivalMinutes > 0
                ? "attendance-value-warning"
                : "attendance-value-normal"
            }
          >
            {record.lateArrivalMinutes > 0
              ? formatAsHours(record.lateArrivalMinutes)
              : "On time"}
          </span>
        ) : (
          <span className="attendance-value-normal">
            {record?.attendanceStatus === "LEAVE" ? "Leave"
              : record?.attendanceStatus === "WEEK_OFF" ? "Week Off"
              : record?.attendanceStatus === "HOLIDAY" ? "Holiday"
              : record?.attendanceStatus === "INACTIVE" ? "Inactive"
              : "No check-in"}
          </span>
        )}
      </td>

      <td>
        {record ? (
          <span
            className={
              record.overtimeMinutes > 0
                ? "attendance-value-positive"
                : "attendance-value-normal"
            }
          >
            {record.overtimeMinutes > 0
              ? formatAsHours(record.overtimeMinutes)
              : "-"}
          </span>
        ) : (
          <span className="attendance-value-normal">-</span>
        )}
      </td>
    </tr>
  ))}

  {!loading && visibleRows.length === 0 && (
    <tr>
      <td colSpan={8}>
        <div className="attendance-empty">
          <div className="attendance-empty-icon">-</div>
          <strong>No active employees found</strong>
          <span>
            There are no employees matching the selected filter.
          </span>
        </div>
      </td>
    </tr>
  )}
</tbody>
          </table>
        </div>
      </section>

      <section className="panel">
        <div className="panel-header">
          <div>
            <p className="eyebrow">Last 30 days</p>
            <h3>{historyPerson ? `${historyPerson.fullName} - last 30 days` : "Last 30 days"}</h3>
            {historyEmployeeId ? (
              <HoursTotals records={history} now={currentTime} />
            ) : (
              <p>Choose one employee. Each person's today, month, and history stay separate.</p>
            )}
          </div>
        </div>
        <div className="employees-table-wrap month-history">
          <table className="employees-table">
            <thead>
              <tr>
                <th>Date</th>
                <th>Check in</th>
                <th>Check out</th>
                <th>Working hours</th>
                <th>Extra working hours</th>
                {!hideAttendanceFlags && <th>Flags</th>}
                <th>Deduction</th>
              </tr>
            </thead>
            <tbody>
              {historyEmployeeId ? attendance.monthDateKeys().slice().reverse().map((date) => {
                const row = history.find((item) => item.attendanceDate?.slice(0, 10) === date);
                const checkOut = attendance.shownCheckOut(row, currentTime);
                return (
                <tr key={date}>
                  <td>{formatDate(date)}</td>
                  <td>{row ? formatTime(row.checkInTime) : "-"}</td>
                  <td>{checkOut ? formatTime(checkOut) : row?.checkInTime ? "Still in" : "-"}</td>
                  <td>{row?.checkInTime
                    ? `${formatAsHours(attendance.dayCountedMinutes(row, currentTime))} - ${attendance.isLunchBreak(row, currentTime) ? "On lunch" : row?.attendanceStatus === "IDLE" ? "Idle checkout" : attendance.dayIsComplete(row, currentTime) ? "Complete" : "Still in"}`
                    : row?.attendanceStatus === "LEAVE" ? "Leave"
                    : row?.attendanceStatus === "WEEK_OFF" ? "Week Off"
                    : row?.attendanceStatus === "HOLIDAY" ? "Holiday"
                    : row?.attendanceStatus === "INACTIVE" ? "Inactive"
                    : "No check-in"}</td>
                  <td>{row?.checkInTime ? formatAsHours(attendance.dayExtraMinutes(row, currentTime)) : "-"}</td>
                  {!hideAttendanceFlags && (
                    <td>
                      {[
                        row?.attendanceStatus === "LEAVE" ? "Leave" : "",

                        row?.attendanceStatus === "WEEK_OFF" ? "Week Off" : "",

                        row?.attendanceStatus === "HOLIDAY" ? "Holiday" : "",

                        row?.attendanceStatus === "LUNCH" ? "On lunch" : "",
                        row?.attendanceStatus === "IDLE" ? "Idle checkout" : "",
                        row?.lateWarning ? "Late" : "",
                        row?.yellowFlag && row?.attendanceStatus !== "IDLE" ? "Inactive" : "",
                        row?.blueFlag && !row?.checkOutTime ? "No check-out" : "",
                      ].filter(Boolean).join(", ") || "-"}
                    </td>
                  )}
                  <td>{row?.deductedMinutes ? formatAsHours(row.deductedMinutes) : "-"}</td>
                </tr>
                );
              }) : (
                <tr>
                  <td colSpan={hideAttendanceFlags ? 6 : 7}>Select an employee to see the last 30 days.</td>
                </tr>
              )}
            </tbody>
          </table>
        </div>
      </section>

      {isManagementRole && (
        <section className="panel">
          <div className="panel-header">
            <div>
              <p className="eyebrow">Audit</p>
              <h3>Who changed attendance</h3>
              <p>Check-in, check-out, and flags are recorded with the person who made the change.</p>
            </div>
          </div>
          <div className="employees-table-wrap">
            <table className="employees-table">
              <thead>
                <tr>
                  <th>When</th>
                  <th>Who</th>
                  <th>Action</th>
                  <th>Detail</th>
                </tr>
              </thead>
              <tbody>
                {audit.map((entry) => (
                  <tr key={entry.id}>
                    <td>{formatDate(String(entry.createdAt).slice(0, 10))} - {formatTime(entry.createdAt)}</td>
                    <td>{entry.actorName}</td>
                    <td>{entry.action}</td>
                    <td>{entry.detail}</td>
                  </tr>
                ))}
                {audit.length === 0 && (
                  <tr>
                    <td colSpan={4}>No attendance changes recorded yet.</td>
                  </tr>
                )}
              </tbody>
            </table>
          </div>
        </section>
      )}
    </>
  );
}
