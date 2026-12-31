import { useEffect, useState } from "react";
import { useNavigate } from "react-router-dom";
import {
  downloadPayslipPdf,
  emailPayslip,
  getCurrentEmployee,
  getCyondSiteEngineerAttendance,
  getEmployees,
  type CyondSiteEngineerAttendanceResponse,
  getHolidays,
  getPayrollRecords,
  type PayrollRecord,
  type CompanyHoliday,
  type EmployeeResponse,
} from "../api";
import {
  checkOut,
  officeCheckIn,
  readOfficeLocation,
  startLunch,
  endLunch,
  createLeave,
  updateLeaveStatus,
  getAttendanceByDate,
  getAttendanceRange,
  getDailyCheckInCounts,
  getEmployeeAttendance,
  getLeaves,
  clockedWorkMinutes,
  dayCountedSeconds,
  dayExtraSeconds,
  formatHoursSeconds,
  isLunchBreak,
  isWindowsComputer,
  checkoutReasonLabel,
  monthDateKeys,
  shownCheckOut,
  type AttendanceRecord,
  type DailyCheckInCount,
  type LeaveRequest,
} from "../attendance";
import { isCompanyMatch } from "../utils/company";
import { getWorkspaceCompany } from "../utils/workspace";
import "./Dashboard.css";

const DUTY_CHOICES = [
  { type: "WFH", label: "Work from home" },
  { type: "SITE_MORNING", label: "Morning site visit" },
  { type: "SITE_AFTERNOON", label: "Afternoon site visit" },
  { type: "SITE_EVENING", label: "Evening site visit" },
] as const;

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

function dutyName(value?: string) {
  return DUTY_CHOICES.find((choice) => choice.type === value)?.label || "Leave";
}

type HolidayMark = { date: string; name: string };

const HOLIDAYS_2027: HolidayMark[] = [
  { date: "2027-01-01", name: "New Year" },
  { date: "2027-01-15", name: "Sankranthi" },
  { date: "2027-01-26", name: "Republic Day" },
  { date: "2027-03-10", name: "Ramzan" },
  { date: "2027-04-07", name: "Ugadi" },
  { date: "2027-06-07", name: "Bakrid" },
  { date: "2027-08-04", name: "Ganesh Chathurthi" },
  { date: "2027-10-02", name: "Gandhi Jayanthi" },
  { date: "2027-10-29", name: "Diwali" },
  { date: "2027-12-25", name: "Christmas" },
];

const MONTHLY_WORKING_DAYS_2027 = [
  { month: "January", cyond: 23, gorle: 22 },
  { month: "February", cyond: 24, gorle: 23 },
  { month: "March", cyond: 26, gorle: 25 },
  { month: "April", cyond: 25, gorle: 24 },
  { month: "May", cyond: 26, gorle: 25 },
  { month: "June", cyond: 25, gorle: 24 },
  { month: "July", cyond: 27, gorle: 26 },
  { month: "August", cyond: 25, gorle: 24 },
  { month: "September", cyond: 26, gorle: 25 },
  { month: "October", cyond: 24, gorle: 23 },
  { month: "November", cyond: 26, gorle: 25 },
  { month: "December", cyond: 26, gorle: 25 },
];

function kolkataClock(now = new Date()) {
  const parts = new Intl.DateTimeFormat("en-GB", {
    timeZone: "Asia/Kolkata",
    hour: "2-digit",
    minute: "2-digit",
    hourCycle: "h23",
  }).formatToParts(now);
  const hour = Number(parts.find((part) => part.type === "hour")?.value ?? "0");
  const minute = Number(parts.find((part) => part.type === "minute")?.value ?? "0");
  return { hour, minute };
}

function todayIso() {
  const now = new Date();
  const month = String(now.getMonth() + 1).padStart(2, "0");
  const day = String(now.getDate()).padStart(2, "0");
  return `${now.getFullYear()}-${month}-${day}`;
}

function clock(value?: string) {
  const match = String(value ?? "").match(/(\d{2}):(\d{2})/);
  return match ? `${match[1]}:${match[2]}` : "";
}

function asList<T>(value: unknown): T[] {
  return Array.isArray(value) ? value : [];
}

function upcomingHolidays(extra: CompanyHoliday[], company: string): HolidayMark[] {
  const marks: HolidayMark[] = [...HOLIDAYS_2027];

  for (const holiday of asList<CompanyHoliday>(extra)) {
    if (!holiday?.holidayDate) {
      continue;
    }
    const code = holiday.companyCode?.trim();
    if (code && !isCompanyMatch(code, company)) {
      continue;
    }
    if (holiday.holidayDate >= "2027-01-01" && holiday.holidayDate <= "2027-12-31") {
      marks.push({ date: holiday.holidayDate, name: holiday.name });
    }
  }

  return marks
    .sort((a, b) => a.date.localeCompare(b.date))
    .filter((holiday, index, all) => all.findIndex((item) => item.date === holiday.date) === index);
}

function formatTimer(totalSeconds: number) {
  const safe = Math.max(0, totalSeconds);
  const hours = Math.floor(safe / 3600);
  const minutes = Math.floor((safe % 3600) / 60);
  const seconds = safe % 60;
  return `${hours}:${String(minutes).padStart(2, "0")}:${String(seconds).padStart(2, "0")}`;
}

function isoDate(date: Date) {
  const month = String(date.getMonth() + 1).padStart(2, "0");
  const day = String(date.getDate()).padStart(2, "0");
  return `${date.getFullYear()}-${month}-${day}`;
}

function spanDates(kind: "week" | "lastWeek") {
  const today = new Date();
  const weekday = today.getDay();
  const mondayOffset = weekday === 0 ? 6 : weekday - 1;
  const start = new Date(today.getFullYear(), today.getMonth(), today.getDate() - mondayOffset);
  if (kind === "lastWeek") {
    start.setDate(start.getDate() - 7);
  }
  return Array.from({ length: 6 }, (_, index) => {
    const date = new Date(start.getFullYear(), start.getMonth(), start.getDate() + index);
    return isoDate(date);
  });
}

function isListedEmployee(role?: string) {
  return (role || "EMPLOYEE").toUpperCase() === "EMPLOYEE";
}

function displayDate(value?: string) {
  if (!value) {
    return "";
  }
  const parsed = new Date(`${value.slice(0, 10)}T00:00:00`);
  if (Number.isNaN(parsed.getTime())) {
    return value;
  }
  return parsed.toLocaleDateString("en-IN", { day: "2-digit", month: "short", year: "numeric" });
}

export default function Dashboard() {
  const navigate = useNavigate();
  const company = getWorkspaceCompany() ?? "CYOND";
  const [me, setMe] = useState<EmployeeResponse | null>(null);
  const [selfRecord, setSelfRecord] = useState<AttendanceRecord | null>(null);
  const [selfHistory, setSelfHistory] = useState<AttendanceRecord[]>([]);
  const [people, setPeople] = useState<EmployeeResponse[]>([]);
  const [todayRows, setTodayRows] = useState<AttendanceRecord[]>([]);
  const [week, setWeek] = useState<Array<{ label: string; present: number }>>([]);
  const [leaves, setLeaves] = useState<LeaveRequest[]>([]);
  const [holidays, setHolidays] = useState<HolidayMark[]>([]);
  const [loading, setLoading] = useState(true);
  const [personHistoryLoading, setPersonHistoryLoading] = useState(false);
  const [error, setError] = useState("");
  const [refreshTick, setRefreshTick] = useState(0);
  const [lunchEmployeeId, setLunchEmployeeId] = useState("");
  const [punching, setPunching] = useState(false);
  const [punchNote, setPunchNote] = useState("");
  const [personHistory, setPersonHistory] = useState<AttendanceRecord[]>([]);
  const [rangeRows, setRangeRows] = useState<AttendanceRecord[]>([]);
  const [rosterView, setRosterView] = useState<"date" | "week" | "lastWeek" | "month">("date");
  const [rosterOpen, setRosterOpen] = useState(false);
  const [rosterDate, setRosterDate] = useState(todayIso);
  const [clockNow, setClockNow] = useState(() => new Date());
  const [payrollRows, setPayrollRows] = useState<PayrollRecord[]>([]);
  const [payslipId, setPayslipId] = useState("");
  const [exceptionOpen, setExceptionOpen] = useState<"" | "checkin" | "checkout" | "lunch">("");
  const [payslipBusy, setPayslipBusy] = useState<"" | "download" | "email">("");
  const [payslipNote, setPayslipNote] = useState("");
  const [dutyBusy, setDutyBusy] = useState("");
  const [dutyNote, setDutyNote] = useState("");
  const [dailyCounts, setDailyCounts] = useState<DailyCheckInCount[]>([]);
  const [pickedDay, setPickedDay] = useState("");
  const [pickedRows, setPickedRows] = useState<AttendanceRecord[]>([]);
  const [pickedLoading, setPickedLoading] = useState(false);
  const [showAllDays, setShowAllDays] = useState(false);
  const [teamOpen, setTeamOpen] = useState(true);
  const [siteEngineerAttendance, setSiteEngineerAttendance] =
    useState<CyondSiteEngineerAttendanceResponse | null>(null);
  const [siteEngineerLoading, setSiteEngineerLoading] = useState(false);
  const [siteEngineerError, setSiteEngineerError] = useState("");

  useEffect(() => {
    if (!me) return;
    const refresh = () => {
      void getEmployeeAttendance(me.id).then((history) => {
        setSelfHistory(history);
        setSelfRecord(history.find((row) => row.attendanceDate?.slice(0, 10) === todayIso()) ?? null);
      }).catch((err) => setPunchNote(err instanceof Error ? err.message : "Unable to refresh attendance."));
    };
    window.addEventListener("nexushr-attendance-refresh", refresh);
    return () => window.removeEventListener("nexushr-attendance-refresh", refresh);
  }, [me]);

  useEffect(() => {
    let cancelled = false;
    const today = todayIso();
    const dates = monthDateKeys();
    const from = dates[0];
    const to = dates[dates.length - 1];
    Promise.all([
      getCurrentEmployee(),
      getEmployees().catch(() => [] as EmployeeResponse[]),
      getAttendanceByDate(today),
    ])
      .then(([current, employees, attendance]) => {
        if (cancelled) {
          return;
        }
        setMe(current);
        void getEmployeeAttendance(current.id)
          .then((history) => {
            if (!cancelled) {
              setSelfHistory(history);
              const todayRecord = history.find((row) => row.attendanceDate?.slice(0, 10) === today);
        if (todayRecord) setSelfRecord(todayRecord);
            }
          })
          .catch(() => undefined);
        const companyPeople = asList<EmployeeResponse>(employees).filter((employee) =>
          isCompanyMatch(employee.companyCode, company) && employee.active);
        const listedPeople = companyPeople.filter((employee) => isListedEmployee(employee.roleType));
        const listedIds = new Set(listedPeople.map((employee) => employee.id));
        const rows = asList<AttendanceRecord>(attendance).filter((row) =>
          isListedEmployee(row.employee?.roleType)
          && (isCompanyMatch(row.employee?.companyCode, company) || listedIds.has(row.employee?.id ?? -1)));
        setPeople(listedPeople);
        setTodayRows(rows);
        setSelfRecord(current?.id
          ? asList<AttendanceRecord>(attendance).find((row) => row.employee?.id === current.id) ?? null
          : null);
      })
      .catch((err) => {
        if (!cancelled) {
          setError(err instanceof Error ? err.message : "Unable to load the dashboard.");
        }
      })
      .finally(() => {
        if (!cancelled) {
          setLoading(false);
        }
      });

    Promise.all([
      getLeaves().catch(() => [] as LeaveRequest[]),
      getHolidays().catch(() => [] as CompanyHoliday[]),
      getPayrollRecords().catch(() => [] as PayrollRecord[]),
      getDailyCheckInCounts(company).catch(() => [] as DailyCheckInCount[]),
    ]).then(([leaveRows, extraHolidays, payroll, counts]) => {
      if (cancelled) {
        return;
      }
      setLeaves(asList<LeaveRequest>(leaveRows).filter((leave) => isCompanyMatch(leave.employee?.companyCode, company)));
      setHolidays(upcomingHolidays(asList<CompanyHoliday>(extraHolidays), company));
      const slips = asList<PayrollRecord>(payroll)
        .filter((row) => row?.employee && isCompanyMatch(row.employee.companyCode, company))
        .sort((a, b) => b.payMonth.localeCompare(a.payMonth));
      setPayrollRows(slips);
      setPayslipId((currentId) => currentId || (slips[0] ? String(slips[0].id) : ""));
      setDailyCounts(asList<DailyCheckInCount>(counts));
    }).catch(() => undefined);

    getAttendanceRange(from, to)
      .catch(() =>
        Promise.all(dates.slice(-7).map((date) => getAttendanceByDate(date).catch(() => [] as AttendanceRecord[])))
          .then((days) => days.flat()),
      )
      .then((history) => {
        if (cancelled) {
          return;
        }
        const monthRows = asList<AttendanceRecord>(history).filter((row) =>
          isCompanyMatch(row.employee?.companyCode, company) && isListedEmployee(row.employee?.roleType),
        );
        const byDate = new Map<string, AttendanceRecord[]>();
        for (const row of monthRows) {
          const key = String(row.attendanceDate ?? "").slice(0, 10);
          const bucket = byDate.get(key) ?? [];
          bucket.push(row);
          byDate.set(key, bucket);
        }
        setRangeRows(monthRows);
        setWeek(dates.slice(-7).map((date) => ({
          label: date.slice(8),
          present: (byDate.get(date) ?? []).filter((row) =>
            row.checkInTime
            && row.attendanceStatus !== "INACTIVE",
          ).length,
        })));
      })
      .catch(() => undefined);

    const refreshWhenShown = () => {
      if (document.visibilityState === "visible") {
        setRefreshTick((tick) => tick + 1);
      }
    };
    document.addEventListener("visibilitychange", refreshWhenShown);
    return () => {
      cancelled = true;
      document.removeEventListener("visibilitychange", refreshWhenShown);
    };
  }, [company, refreshTick]);

  useEffect(() => {
    if (company !== "CYOND" || me?.roleType !== "HR") {
      setSiteEngineerAttendance(null);
      setSiteEngineerError("");
      setSiteEngineerLoading(false);
      return;
    }

    let cancelled = false;
    const month = todayIso().slice(0, 7);

    setSiteEngineerLoading(true);
    setSiteEngineerError("");

    getCyondSiteEngineerAttendance(month)
      .then((result) => {
        if (!cancelled) {
          setSiteEngineerAttendance(result);
        }
      })
      .catch((err) => {
        if (!cancelled) {
          setSiteEngineerAttendance(null);
          setSiteEngineerError(
            err instanceof Error
              ? err.message
              : "Unable to load Site Engineer attendance.",
          );
        }
      })
      .finally(() => {
        if (!cancelled) {
          setSiteEngineerLoading(false);
        }
      });

    return () => {
      cancelled = true;
    };
  }, [company, me?.roleType, refreshTick]);

  useEffect(() => {
    if (!lunchEmployeeId) {
      setPersonHistory([]);
      setPersonHistoryLoading(false);
      return;
    }
    let cancelled = false;
    setPersonHistoryLoading(true);
    getEmployeeAttendance(Number(lunchEmployeeId))
      .then((rows) => {
        if (!cancelled) {
          setPersonHistory(rows);
        }
      })
      .catch(() => {
        if (!cancelled) {
          setPersonHistory([]);
        }
      })
      .finally(() => {
        if (!cancelled) {
          setPersonHistoryLoading(false);
        }
      });
    return () => {
      cancelled = true;
    };
  }, [lunchEmployeeId, refreshTick]);

  useEffect(() => {
    const timer = window.setInterval(() => setClockNow(new Date()), 1000);
    return () => window.clearInterval(timer);
  }, []);

  if (loading) {
    return (
      <div className="page-loading">
        <div className="loading-spinner"></div>
        <strong>Loading workforce dashboard</strong>
      </div>
    );
  }

  if (error) {
    return (
      <div className="page-heading">
        <h2>Workforce Dashboard</h2>
        <p>{error}</p>
      </div>
    );
  }

  const today = todayIso();
  const present = todayRows.filter((row) => row.checkInTime && row.attendanceStatus !== "INACTIVE");
  const onLeave = leaves.filter((leave) => {
    const kind = String(leave.leaveType ?? "");
    const timeOff = !DUTY_CHOICES.some((choice) => choice.type === kind);
    const start = String(leave.startDate ?? "").slice(0, 10);
    const end = String(leave.endDate ?? leave.startDate ?? "").slice(0, 10);
    return leave.status === "APPROVED" && timeOff && start <= today && end >= today;
  });
  const pending = leaves.filter((leave) => leave.status === "PENDING");
  const nowForMissing = new Date();
  const kolkata = kolkataClock(nowForMissing);
  const missingCheckInDue = kolkata.hour > 11 || (kolkata.hour === 11 && kolkata.minute >= 0);
  const checkoutMissedDue = kolkata.hour >= 23;
  const activePeople = people.filter((person) => person.active);
  const onLeaveIds = new Set(onLeave.map((leave) => leave.employee?.id).filter((id): id is number => typeof id === "number"));
  const missedCheckInPeople = missingCheckInDue
    ? activePeople.filter((person) =>
        !onLeaveIds.has(person.id)
        && !todayRows.some((row) => row.employee?.id === person.id && row.checkInTime),
      )
    : [];
  const missedCheckOutPeople = todayRows.filter((row) =>
    row.checkInTime
    && !row.checkOutTime
    && row.employee
    && row.attendanceStatus !== "INACTIVE",
  );
  const onLunchPeople = todayRows.filter((row) =>
    row.checkInTime
    && row.employee
    && !row.employee.siteVisitor
    && row.attendanceStatus === "LUNCH",
  );
  const idleCheckedOut = todayRows.filter((row) =>
    row.checkInTime
    && row.employee
    && row.attendanceStatus === "IDLE",
  );
  const windowsPunch = isWindowsComputer();
  const late = todayRows.filter((row) => row.lateWarning || (row.lateArrivalMinutes ?? 0) > 0).length;
  const shownPeople = rosterOpen ? activePeople : activePeople.slice(0, 6);
  const onboardingCount = activePeople.filter((person) =>
    person.lifecycleStatus === "PENDING_ONBOARDING" || person.lifecycleStatus === "PENDING_APPROVAL",
  ).length;
  const offboardingCount = people.filter((person) => person.lifecycleStatus === "OFFBOARDING").length;
  const offboardedCount = people.filter((person) => person.lifecycleStatus === "OFFBOARDED").length;
  const waiting = [...pending].sort((a, b) => String(a.startDate ?? "").localeCompare(String(b.startDate ?? "")));
  const dutyToday = leaves.filter((leave) =>
    DUTY_CHOICES.some((choice) => choice.type === leave.leaveType)
    && leave.status !== "REJECTED"
    && String(leave.startDate ?? "").slice(0, 10) <= today
    && String(leave.endDate ?? leave.startDate ?? "").slice(0, 10) >= today,
  );
  function attendanceTime(employeeId?: number) {
    const row = (employeeId === me?.id && selfRecord?.checkInTime ? selfRecord : undefined)
      ?? todayRows.find((item) => item.employee?.id === employeeId && item.checkInTime);
    if (!row?.checkInTime) {
      return "No check-in yet";
    }
    const minutes = clockedWorkMinutes(row, clockNow);
    const checkOut = shownCheckOut(row);
    const state = row.attendanceStatus === "LUNCH"
      ? `On lunch ${clock(checkOut)}`
      : row.attendanceStatus === "IDLE"
        ? `Idle checkout ${clock(checkOut)}`
        : checkOut
          ? `Check out ${clock(checkOut)}`
          : "Still in";
    const extra = dayExtraSeconds(row, clockNow);
    const reason = row.checkoutReason ? `  ${checkoutReasonLabel(row.checkoutReason)}` : "";
    return `Check in ${clock(row.checkInTime)}  ${state}  ${Math.floor(minutes / 60)}h ${minutes % 60}m${extra > 0 ? `  Extra ${formatHoursSeconds(extra)}` : ""}${reason}`;
  }
  const idleWarnings = todayRows.filter((row) => row.yellowFlag).length;
  const maxPresent = Math.max(1, ...week.map((day) => day.present));
  const now = new Date();
  const displayName = me?.fullName || localStorage.getItem("nexushr_user") || "there";
  const myRecord = selfRecord ?? todayRows.find((row) => row.employee?.id === me?.id);
  const selfOpen = Boolean(myRecord?.checkInTime && !myRecord?.checkOutTime);
  const selfOut = Boolean(myRecord?.checkOutTime);
  const idleOut = myRecord?.attendanceStatus === "IDLE" && selfOut;
  const onLunch = isLunchBreak(myRecord, clockNow);
  const finishedDay = selfOut && !onLunch && !idleOut;
  const dayFull = dayCountedSeconds(myRecord, clockNow) >= 9 * 60 * 60;
  const extraSeconds = dayExtraSeconds(myRecord, clockNow);
  const lunchStarted = onLunch ? new Date(String(myRecord?.checkOutTime)).getTime() : 0;
  const lunchSeconds = lunchStarted ? Math.max(0, Math.floor((clockNow.getTime() - lunchStarted) / 1000)) : 0;
  const workSeconds = dayCountedSeconds(myRecord, clockNow) + dayExtraSeconds(myRecord, clockNow);
  const selfMonthPrefix = todayIso().slice(0, 7);
  const selfMonthRows = selfHistory.filter((row) => String(row.attendanceDate).startsWith(selfMonthPrefix));
  const selfMonthSeconds = selfMonthRows.reduce((sum, row) => sum + dayCountedSeconds(row, clockNow), 0);
  const selfMonthExtraSeconds = selfMonthRows.reduce((sum, row) => sum + dayExtraSeconds(row, clockNow), 0);
  const selfHistorySeconds = selfHistory.reduce((sum, row) => sum + dayCountedSeconds(row, clockNow), 0);
  const lunchPerson = people.find((person) => String(person.id) === lunchEmployeeId);
  async function openDay(date: string) {
    const day = date.slice(0, 10);
    setPickedDay(day);
    setRosterDate(day);
    setRosterView("date");
    setLunchEmployeeId("");
    setPickedLoading(true);
    try {
      const rows = await getAttendanceByDate(day);
      setPickedRows(asList<AttendanceRecord>(rows).filter((row) =>
        isListedEmployee(row.employee?.roleType)
        && (isCompanyMatch(row.employee?.companyCode, company) || people.some((person) => person.id === row.employee?.id)),
      ));
    } catch {
      setPickedRows([]);
    } finally {
      setPickedLoading(false);
    }
  }

  function viewAllToday() {
    setLunchEmployeeId("");
    setPunchNote("");
    window.setTimeout(() => {
      document.getElementById("employee-month")?.scrollIntoView({ behavior: "smooth", block: "start" });
    }, 0);
  }

  function openEmployeeMonth(employeeId?: number) {
    if (!employeeId) {
      return;
    }
    setLunchEmployeeId(String(employeeId));
    setPunchNote("");
    window.setTimeout(() => {
      document.getElementById("employee-month")?.scrollIntoView({ behavior: "smooth", block: "start" });
    }, 0);
  }

  async function punchSelf(kind: "out" | "in" | "lunch-start" | "lunch-end") {
    if (!me) {
      return;
    }
    setPunching(true);
    setPunchNote("");
    try {
      const saved = await (kind === "out" ? checkOut() : kind === "in" ? officeCheckIn() : kind === "lunch-start" ? startLunch() : endLunch());
      setSelfRecord(saved);
      setPunchNote(kind === "out" ? "Checked out." : kind === "in" ? "Checked in." : kind === "lunch-start" ? "Lunch started." : "Lunch ended.");
      setRefreshTick((value) => value + 1);
    } catch (err) {
      setPunchNote(
        err instanceof Error
          ? err.message.replace(/^Attendance API failed:\s*/i, "")
          : "The punch could not be saved.",
      );
    } finally {
      setPunching(false);
    }
  }



  const selectedSlip = payrollRows.find((row) => String(row.id) === payslipId) ?? null;

  async function downloadSelectedPayslip() {
    if (!selectedSlip) {
      setPayslipNote("No payslip yet. Calculate pay on the Payroll page first.");
      return;
    }
    setPayslipBusy("download");
    setPayslipNote("");
    try {
      const pdf = await downloadPayslipPdf(selectedSlip.id);
      const url = window.URL.createObjectURL(pdf);
      const link = document.createElement("a");
      const companyPrefix = (selectedSlip.employee.companyCode || company).replace(/[^A-Za-z0-9]+/g, "");
      link.href = url;
      link.download = `${companyPrefix}-Payslip-${selectedSlip.employee.employeeCode}-${selectedSlip.payMonth}.pdf`;
      document.body.appendChild(link);
      link.click();
      link.remove();
      window.URL.revokeObjectURL(url);
      setPayslipNote("Payslip downloaded.");
    } catch (err) {
      setPayslipNote(err instanceof Error ? err.message : "Unable to download payslip.");
    } finally {
      setPayslipBusy("");
    }
  }

  async function emailSelectedPayslip() {
    if (!selectedSlip) {
      setPayslipNote("No payslip yet. Calculate pay on the Payroll page first.");
      return;
    }
    setPayslipBusy("email");
    setPayslipNote("");
    try {
      await emailPayslip(selectedSlip.id);
      setPayslipNote(`Payslip emailed only to ${selectedSlip.employee.fullName}.`);
    } catch (err) {
      setPayslipNote(err instanceof Error ? err.message : "Unable to email payslip.");
    } finally {
      setPayslipBusy("");
    }
  }

  return (
    <div className="hr-home">
      <header className="hr-home-head">
        <div>
          <p className="eyebrow">Operations  {company === "GORLE" ? "Gorle Group" : "CYOND"}</p>
          <h2 title="A day is 9 hours. Check out does not start lunch. Start lunch is manual. Desktop idle over 30 minutes checks out. Three idle warnings cut half a day.">
            Good day, {displayName}
          </h2>
          <p>As of {now.toLocaleTimeString("en-IN", { hour: "2-digit", minute: "2-digit" })}  live workforce view</p>
        </div>
        <time dateTime={today}>
          {now.toLocaleDateString("en-IN", { weekday: "short", day: "2-digit", month: "short", year: "numeric" })}
        </time>
      </header>

      <section className="hr-card">
        <div className="hr-card-title">
          <h3>Your profile</h3>
        </div>
        {me ? (
          <>
            <p>{me.fullName}  {me.employeeCode}  {me.designation || me.roleType}</p>
            <p>{me.email}{me.phone ? `  ${me.phone}` : ""}  {me.department || "No department"}  {me.companyName || me.companyCode}</p>
            <p>{myRecord?.checkInTime ? attendanceTime(me.id) : "No check-in yet"}</p>
          </>
        ) : (
          <p className="hr-empty">Your profile did not load. Sign in again.</p>
        )}
      </section>

      <section className="hr-kpis">
        <button type="button" onClick={() => navigate("/employees")}>
          <span>Headcount</span>
          <strong>{activePeople.length}</strong>
          <em>{company === "GORLE" ? "Gorle Group employees" : "CYOND employees"}</em>
        </button>
        <button type="button" onClick={() => setTeamOpen((open) => !open)}>
          <span>Teams</span>
          <strong>{teamGroups(activePeople).length}</strong>
          <em>{teamOpen ? "Hide teams" : "View teams"}</em>
        </button>
        <button type="button" onClick={() => navigate("/attendance")}>
          <span>Present</span>
          <strong>{present.length}</strong>
          <em>{people.length ? `${Math.round((present.length / people.length) * 100)}% of headcount` : "checked in"}</em>
        </button>
        <button type="button" onClick={() => navigate("/attendance")}>
          <span>On site</span>
          <strong>{todayRows.filter((row) => row.checkInTime && row.employee?.siteVisitor).length}</strong>
          <em>site check-in</em>
        </button>
        <button type="button" onClick={viewAllToday}>
          <span>Not checked in</span>
          <strong>{Math.max(0, activePeople.length - present.length)}</strong>
          <em>{missingCheckInDue ? "after 11:00" : "before 11:00"}</em>
        </button>
        <button type="button" onClick={() => navigate("/leave")}>
          <span>On leave</span>
          <strong>{onLeave.length}</strong>
          <em>approved leave today</em>
        </button>
        <button type="button" onClick={() => navigate("/attendance")}>
          <span>Late</span>
          <strong>{late}</strong>
          <em>after 10:15</em>
        </button>
      </section>

      {teamOpen && (
        <section className="hr-card" id="hr-teams">
          <div className="hr-card-title">
            <h3>Teams</h3>
            <button type="button" onClick={() => navigate("/employees")}>Open directory</button>
          </div>
          <p className="hr-empty">
            {company === "GORLE" ? "Gorle Group" : "CYOND"} teams by department. Click a name to open that persons month.
          </p>
          {activePeople.length === 0 ? (
            <p className="hr-empty">No employees in this company.</p>
          ) : (
            <div className="team-board">
              {teamGroups(activePeople).map(([department, members]) => (
                <article key={department} className="team-card">
                  <h3>{department}</h3>
                  <ul>
                    {members.map((person) => (
                      <li key={person.id}>
                        <button type="button" className="table-action" onClick={() => openEmployeeMonth(person.id)}>
                          <strong>{person.fullName}</strong>
                        </button>
                        <span>
                          {[
                            person.designation || person.roleType,
                            person.roleType === "MANAGER" ? "Manager" : null,
                            person.employeeCode,
                          ].filter(Boolean).join("  ")}
                        </span>
                      </li>
                    ))}
                  </ul>
                </article>
              ))}
            </div>
          )}
        </section>
      )}

      {company === "CYOND" && me?.roleType === "HR" && (
        <section className="hr-card" id="cyond-site-engineer-attendance">
          <div className="hr-card-title">
            <h3>CYOND Site Engineer Attendance</h3>
            <span>{siteEngineerAttendance?.month || todayIso().slice(0, 7)}</span>
          </div>

          {siteEngineerLoading ? (
            <p className="hr-empty">Loading Site Engineer attendance...</p>
          ) : siteEngineerError ? (
            <p className="hr-empty">{siteEngineerError}</p>
          ) : !siteEngineerAttendance?.engineers?.length ? (
            <p className="hr-empty">No matching Site Engineer records found in NexusHR.</p>
          ) : (
            <>
              <div className="hr-kpis">
                <div>
                  <span>Engineers matched</span>
                  <strong>{siteEngineerAttendance.engineerCount}</strong>
                </div>
                <div>
                  <span>Monthly actual hours</span>
                  <strong>{Number(siteEngineerAttendance.totalActualWorkingHours).toFixed(2)} h</strong>
                </div>
                <div>
                  <span>Monthly credited hours</span>
                  <strong>{Number(siteEngineerAttendance.totalCreditedWorkingHours).toFixed(2)} h</strong>
                </div>
              </div>

              <div className="hr-history-table">
                <table className="employees-table">
                  <thead>
                    <tr>
                      <th>Site Engineer</th>
                      <th>Today Actual</th>
                      <th>Today Credited</th>
                      <th>Status</th>
                      <th>Monthly Actual</th>
                      <th>Monthly Credited</th>
                    </tr>
                  </thead>
                  <tbody>
                    {siteEngineerAttendance.engineers.map((engineer) => {
                      const todayRecord = engineer.days.find(
                        (day) => day.date?.slice(0, 10) === todayIso(),
                      );

                      return (
                        <tr key={engineer.nexusEmployeeId}>
                          <td>
                            <strong>{engineer.nexusEmployeeName}</strong>
                            <br />
                            <small>{engineer.nexusEmployeeCode}</small>
                          </td>
                          <td>{todayRecord ? `${Number(todayRecord.actual_working_hours).toFixed(2)} h` : "â€”"}</td>
                          <td>{todayRecord ? `${Number(todayRecord.credited_working_hours).toFixed(2)} h` : "â€”"}</td>
                          <td>{todayRecord?.status || "No record"}</td>
                          <td>{Number(engineer.monthlyActualWorkingHours).toFixed(2)} h</td>
                          <td>{Number(engineer.monthlyCreditedWorkingHours).toFixed(2)} h</td>
                        </tr>
                      );
                    })}
                  </tbody>
                </table>
              </div>
            </>
          )}
        </section>
      )}


      <section className="hr-card">
        <div className="hr-card-title">
          <h3>Checked in, day by day</h3>
        </div>
        <p>Use View to see who checked in.</p>
        <div className="hr-history-table">
          <table className="employees-table">
            <thead>
              <tr>
                <th>Date</th>
                <th>People checked in</th>
                <th>View</th>
              </tr>
            </thead>
            <tbody>
              {dailyCounts.length === 0 ? (
                <tr>
                  <td colSpan={3}>No check-ins yet.</td>
                </tr>
              ) : (showAllDays ? dailyCounts : dailyCounts.slice(0, 3)).map((row) => {
                const day = String(row.date).slice(0, 10);
                const open = pickedDay === day;
                return (
                  <tr key={day}>
                    <td>{displayDate(day)}</td>
                    <td>{row.checkedIn}</td>
                    <td>
                      <button
                        type="button"
                        className={open ? "table-action day-view active" : "table-action day-view"}
                        onClick={() => void openDay(day)}
                      >
                        View
                      </button>
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
        {dailyCounts.length > 3 && (
          <button
            type="button"
            className="table-action day-view"
            onClick={() => setShowAllDays((open) => !open)}
          >
            {showAllDays ? "View less" : "View more"}
          </button>
        )}
        {pickedDay && (
          <div className="day-view-panel">
            <strong>{displayDate(pickedDay)}</strong>
            {pickedLoading ? (
              <p>Loading...</p>
            ) : pickedRows.filter((row) => row.checkInTime).length === 0 ? (
              <p>No check-in</p>
            ) : (
              <ul>
                {pickedRows.filter((row) => row.checkInTime).map((row) => {
                  const checkOut = shownCheckOut(row);
                  const extra = dayExtraSeconds(row, clockNow);
                  return (
                    <li key={row.employee?.id ?? row.checkInTime}>
                      <span>{row.employee?.fullName || "Employee"}</span>
                      <span>
                        {clock(row.checkInTime)}
                        {"  "}
                        {checkOut ? clock(checkOut) : "Still in"}
                        {"  "}
                        {formatHoursSeconds(dayCountedSeconds(row, clockNow))}
                        {extra > 0 ? `  Extra ${formatHoursSeconds(extra)}` : ""}
                      </span>
                    </li>
                  );
                })}
              </ul>
            )}
          </div>
        )}
      </section>

      <section className="hr-card">
        <div className="hr-card-title">
          <h3>Work from home and site visit</h3>
        </div>
        <p>A request stays pending until HR approves it. It does not use leave.</p>
        <div className="duty-choices">
          {DUTY_CHOICES.map((choice) => {
            const sent = leaves.find((leave) =>
              leave.employee?.id === me?.id
              && leave.leaveType === choice.type
              && String(leave.startDate ?? "").slice(0, 10) === today
              && leave.status !== "REJECTED",
            );
            const status = sent?.status === "APPROVED" ? "Approved" : sent ? "Waiting for HR" : "Ask HR";
            return (
              <button
                key={choice.type}
                type="button"
                disabled={!me || Boolean(dutyBusy) || Boolean(sent)}
                onClick={() => {
                  if (!me) return;
                  void (async () => {
                    let site: { title: string; latitude: number; longitude: number; accuracy: number } | undefined;
                    if (choice.type.startsWith("SITE_")) {
                      const title = window.prompt("Site title or project name");
                      if (!title?.trim()) return;
                      const place = await readOfficeLocation();
                      if (!place) {
                        setDutyNote("Allow location access, then submit the site visit again.");
                        return;
                      }
                      site = { title: title.trim(), ...place };
                    }
                    setDutyBusy(choice.type);
                    setDutyNote("");
                    try {
                      await createLeave(me.id, today, today, site?.title || choice.label, choice.type, false, site);
                      setDutyNote(`${choice.label} was sent for HR approval.`);
                      setRefreshTick((value) => value + 1);
                    } catch (err) {
                      setDutyNote(err instanceof Error ? err.message : "Unable to send this request.");
                    } finally {
                      setDutyBusy("");
                    }
                  })();
                }}
              >
                <strong>{choice.label}</strong>
                <em>{dutyBusy === choice.type ? "Sending..." : sent ? `${status}  ${attendanceTime(me?.id)}` : status}</em>
              </button>
            );
          })}
        </div>
        {dutyNote && <p>{dutyNote}</p>}
        <h3>Today</h3>
        {dutyToday.length === 0 ? (
          <p className="hr-empty">Nobody is on work from home or a site visit today.</p>
        ) : (
          <ul className="hr-approvals">
            {dutyToday.map((leave) => (
              <li key={leave.id}>
                <span>
                  {dutyName(leave.leaveType)}  {leave.employee?.fullName || "Employee"}  {leave.status === "APPROVED" ? "Approved" : "Waiting for HR"}  {attendanceTime(leave.employee?.id)}
                </span>
                {leave.status === "PENDING" && (
                  <>
                    <button type="button" onClick={() => void updateLeaveStatus(leave.id!, "APPROVED").then(() => setRefreshTick((value) => value + 1))}>Approve</button>
                    <button type="button" onClick={() => {
                      if (window.confirm("Reject this request?")) {
                        void updateLeaveStatus(leave.id!, "REJECTED").then(() => setRefreshTick((value) => value + 1));
                      }
                    }}>Reject</button>
                  </>
                )}
              </li>
            ))}
          </ul>
        )}
      </section>

      <section className="hr-split">
        <article className="hr-card">
          <div className="hr-card-title">
            <h3>Approvals waiting</h3>
            <button type="button" onClick={() => navigate("/leave")}>Open leave</button>
          </div>
          {waiting.length === 0 ? (
            <p className="hr-empty">No leave is waiting.</p>
          ) : (
            <ul className="hr-approvals">
              {waiting.slice(0, 4).map((leave) => {
                const started = leave.startDate ? new Date(`${leave.startDate.slice(0, 10)}T00:00:00`) : null;
                const waited = started ? Math.max(0, Math.round((Date.now() - started.getTime()) / 86400000)) : 0;
                return (
                  <li key={leave.id}>
                    <span>
                      {dutyName(leave.leaveType)}  {leave.employee?.fullName || "Employee"}  {displayDate(leave.startDate)} to {displayDate(leave.endDate)}
                      {waited > 0 ? `  waiting ${waited} day${waited === 1 ? "" : "s"}` : ""}
                    </span>
                    <button type="button" onClick={() => void updateLeaveStatus(leave.id!, "APPROVED").then(() => setRefreshTick((value) => value + 1))}>Approve</button>
                    <button type="button" onClick={() => {
                      if (window.confirm("Reject this leave request?")) {
                        void updateLeaveStatus(leave.id!, "REJECTED").then(() => setRefreshTick((value) => value + 1));
                      }
                    }}>Reject</button>
                  </li>
                );
              })}
            </ul>
          )}
        </article>
        <article className="hr-card">
          <div className="hr-card-title">
            <h3>Exceptions today</h3>
            <button type="button" onClick={viewAllToday}>View all</button>
          </div>
          <p className="hr-exception-line">
            <button type="button" className={exceptionOpen === "checkin" ? "active" : ""} onClick={() => setExceptionOpen((open) => open === "checkin" ? "" : "checkin")}>
              No check-in {missingCheckInDue ? missedCheckInPeople.length : ""}
            </button>
            <button type="button" className={exceptionOpen === "checkout" ? "active" : ""} onClick={() => setExceptionOpen((open) => open === "checkout" ? "" : "checkout")}>
              {checkoutMissedDue ? "Check-out missed" : "Not checked out"} {missedCheckOutPeople.length}
            </button>
            <button type="button" className={exceptionOpen === "lunch" ? "active" : ""} onClick={() => setExceptionOpen((open) => open === "lunch" ? "" : "lunch")}>
              On lunch {onLunchPeople.length}
            </button>
          </p>
          <p className="hr-exception-line">
            <button type="button" onClick={() => navigate("/attendance")}>Idle checkout {idleCheckedOut.length || idleWarnings}</button>
            <button type="button" onClick={() => navigate("/attendance")}>Late {late}</button>
          </p>
        </article>
      </section>

      {exceptionOpen === "checkin" && (
        <section className="hr-card hr-exception-people" id="exception-people">
          <div className="hr-card-title">
            <h3>No check-in</h3>
            <button type="button" onClick={() => setExceptionOpen("")}>Close</button>
          </div>
          {!missingCheckInDue ? (
            <p className="hr-empty">Shown after 11:00.</p>
          ) : missedCheckInPeople.length === 0 ? (
            <p className="hr-empty">Nobody missed check-in.</p>
          ) : (
            <ul>
              {missedCheckInPeople.map((person) => (
                <li key={person.id}>
                  <button type="button" onClick={() => openEmployeeMonth(person.id)}>{person.fullName}</button>
                </li>
              ))}
            </ul>
          )}
        </section>
      )}

      {exceptionOpen === "checkout" && (
        <section className="hr-card hr-exception-people" id="exception-people">
          <div className="hr-card-title">
            <h3>{checkoutMissedDue ? "Check-out missed" : "Not checked out"}</h3>
            <button type="button" onClick={() => setExceptionOpen("")}>Close</button>
          </div>
          {missedCheckOutPeople.length === 0 ? (
            <p className="hr-empty">{checkoutMissedDue ? "Nobody missed check-out." : "Everyone who checked in has checked out."}</p>
          ) : (
            <ul>
              {missedCheckOutPeople.map((row) => (
                <li key={row.employee?.id ?? row.id}>
                  <button type="button" onClick={() => openEmployeeMonth(row.employee?.id)}>{row.employee?.fullName || "Employee"}</button>
                </li>
              ))}
            </ul>
          )}
        </section>
      )}

      {exceptionOpen === "lunch" && (
        <section className="hr-card hr-exception-people" id="exception-people">
          <div className="hr-card-title">
            <h3>On lunch</h3>
            <button type="button" onClick={() => setExceptionOpen("")}>Close</button>
          </div>
          {onLunchPeople.length === 0 ? (
            <p className="hr-empty">Nobody is on lunch right now.</p>
          ) : (
            <ul>
              {onLunchPeople.map((row) => (
                <li key={`lunch-${row.employee?.id ?? row.id}`}>
                  <button type="button" onClick={() => openEmployeeMonth(row.employee?.id)}>{row.employee?.fullName || "Employee"}</button>
                </li>
              ))}
            </ul>
          )}
        </section>
      )}

      <section className="hr-ops">
        <article className="hr-card">
          <div className="hr-card-title">
            <h3>Attendance this week</h3>
            <button type="button" onClick={() => navigate("/attendance")}>Open attendance</button>
          </div>
          <div className="hr-bars" aria-label="Present employees for the last seven days">
            {week.map((day) => (
              <button key={day.label} type="button" onClick={() => navigate("/attendance")}>
                <em>{day.present}</em>
                <span style={{ height: `${Math.max(8, (day.present / maxPresent) * 100)}%` }}></span>
                <small>{day.label}</small>
              </button>
            ))}
          </div>
        </article>
        <article className="hr-card">
          <div className="hr-card-title">
            <h3>Onboarding and exits</h3>
            <button type="button" onClick={() => navigate("/employees?status=Onboarding")}>Open directory</button>
          </div>
          <p className="hr-exception-line">
            <button type="button" onClick={() => navigate("/employees?status=Onboarding")}>Joining {onboardingCount}</button>
            <button type="button" onClick={() => navigate("/employees?status=Offboarding")}>Leaving {offboardingCount}</button>
            <button type="button" onClick={() => navigate("/employees?status=Offboarded")}>Already left {offboardedCount}</button>
          </p>
        </article>
        <article className="hr-card">
          <div className="hr-card-title">
            <h3>2027 Holiday Calendar</h3>
          </div>
          {holidays.length === 0 ? (
            <p className="hr-empty">No holidays are saved yet.</p>
          ) : (
            <ul className="hr-holidays">
              {holidays.map((holiday) => (
                <li key={holiday.date}>
                  <strong>{holiday.name}</strong>
                  <span>{displayDate(holiday.date)}</span>
                </li>
              ))}
            </ul>
          )}
        </article>
      </section>

      <section className="hr-card hr-monthly-summary">
        <div className="hr-card-title">
          <h3>2027 Monthly Working Summary</h3>
          <span>9 scheduled paid hours per working day</span>
        </div>
        <div className="hr-monthly-table-wrap">
          <table className="hr-monthly-table">
            <thead>
              <tr>
                <th>Month</th>
                <th>CYOND Days</th>
                <th>CYOND Hours</th>
                <th>Gorle Days</th>
                <th>Gorle Hours</th>
              </tr>
            </thead>
            <tbody>
              {MONTHLY_WORKING_DAYS_2027.map((row) => (
                <tr key={row.month}>
                  <td>{row.month}</td>
                  <td>{row.cyond}</td>
                  <td>{row.cyond * 9}</td>
                  <td>{row.gorle}</td>
                  <td>{row.gorle * 9}</td>
                </tr>
              ))}
            </tbody>
            <tfoot>
              <tr>
                <th>Annual Total</th>
                <th>303</th>
                <th>2727</th>
                <th>291</th>
                <th>2619</th>
              </tr>
            </tfoot>
          </table>
        </div>
        <p className="hr-empty">
          Both companies exclude Sundays and the 10 listed holidays.
          Gorle Group also excludes second Saturdays; CYOND Saturdays are working days.
        </p>
      </section>
      <section className="hr-card hr-lunch">
        <div>
          <strong>Check in and check out</strong>
          <p className="hr-empty">Check out does not start lunch. Click Start lunch yourself. After 9 hours, check out and extra hours show here. Desktop idle over 30 minutes checks you out.</p>
        </div>
        <div className="hr-timer" aria-live="polite">
          <span>{idleOut ? "Checked out" : onLunch ? "Lunch timer" : finishedDay && dayFull ? "Extra hours" : finishedDay ? "Checked out" : "Work timer"}</span>
          <strong>{onLunch ? formatTimer(lunchSeconds) : finishedDay && dayFull ? formatHoursSeconds(extraSeconds) : formatTimer(workSeconds)}</strong>
          <em>{idleOut ? "Desktop was idle for more than 30 minutes. Check in again to continue." : onLunch ? "Actual lunch is included in paid hours, up to 60 minutes. Daily paid hours are capped at 9 hours." : finishedDay && dayFull ? (extraSeconds > 0 ? "Extra hours after the 9 hour day." : "Working hours are complete.") : finishedDay ? "Checked out. Lunch starts only from Start lunch." : selfOpen ? "Click Start lunch to pause. Check out does not start lunch." : "Check in to start the day."}</em>
        </div>
        <p className="hr-empty">Today: {formatTimer(workSeconds)}  Lunch: {formatTimer((myRecord?.lunchMinutes ?? 0) * 60 + lunchSeconds)}  Today extra: {formatTimer(extraSeconds)}</p>
        <p className="hr-empty">This month: {formatTimer(selfMonthSeconds)}  Extra: {formatTimer(selfMonthExtraSeconds)}  History: {formatTimer(selfHistorySeconds)} across {selfHistory.length} days</p>
        <div className="attendance-actions">
          <button className="primary-button" type="button" disabled={punching || !windowsPunch || !me || selfOpen} onClick={() => void punchSelf("in")}>
            Check in
          </button>
          <button className="secondary-button" type="button" disabled={punching || !windowsPunch || !me || !selfOpen || selfOut} onClick={() => void punchSelf("out")}>
            Check out
          </button>
          <button className="secondary-button" type="button" disabled={punching || !windowsPunch || !me || !selfOpen || selfOut} onClick={() => void punchSelf("lunch-start")}>Start lunch</button>
          <button className="secondary-button" type="button" disabled={punching || !windowsPunch || !me || !selfOut} onClick={() => void punchSelf("lunch-end")}>End lunch</button>
        </div>
        {!windowsPunch && <p className="hr-empty">Check in and check out work on a Windows or Mac computer. A phone cannot punch.</p>}
        {selfOut && <p className="hr-empty">End lunch before checking out.</p>}
        {punchNote && <p className="hr-empty">{punchNote}</p>}
      </section>

      <section className="hr-card hr-payslip">
        <div>
          <strong>Payslip</strong>
          <p className="hr-empty">Download a payslip, or email that same payslip only to the employee.</p>
        </div>
        <label className="hr-date-pick">
          Employee
          <select value={payslipId} onChange={(event) => setPayslipId(event.target.value)}>
            {payrollRows.length === 0 && <option value="">No payslip yet</option>}
            {payrollRows.map((row) => (
              <option key={row.id} value={row.id}>
                {row.employee.fullName}  {row.payMonth}
              </option>
            ))}
          </select>
        </label>
        <div className="attendance-actions">
          <button className="primary-button" type="button" disabled={payslipBusy !== ""} onClick={() => void downloadSelectedPayslip()}>
            {payslipBusy === "download" ? "Downloading..." : "Download payslip"}
          </button>
          <button className="secondary-button" type="button" disabled={payslipBusy !== ""} onClick={() => void emailSelectedPayslip()}>
            {payslipBusy === "email" ? "Emailing..." : "Email payslip"}
          </button>
        </div>
        {payslipNote && <p className="hr-empty">{payslipNote}</p>}
      </section>

      <section className="hr-card" id="employee-month">
        <div className="hr-card-title">
          <h3>{lunchPerson ? `${lunchPerson.fullName}  last 30 days` : "All employees"}</h3>
          {lunchPerson ? (
            <button type="button" onClick={viewAllToday}>View all</button>
          ) : (
            <div className="hr-view-tabs">
              <button type="button" onClick={() => setRosterOpen((open) => !open)}>{rosterOpen ? "View less" : "View all"}</button>
              <button type="button" className={rosterView === "date" ? "active" : ""} onClick={() => setRosterView("date")}>Date</button>
              <button type="button" className={rosterView === "week" ? "active" : ""} onClick={() => setRosterView("week")}>Week</button>
              <button type="button" className={rosterView === "lastWeek" ? "active" : ""} onClick={() => setRosterView("lastWeek")}>Last week</button>
              <button type="button" className={rosterView === "month" ? "active" : ""} onClick={() => setRosterView("month")}>Month</button>
            </div>
          )}
        </div>
        {lunchPerson ? (
          <p className="hr-empty">Only {lunchPerson.fullName}'s check-in, check-out, and working hours. View all returns to everyone.</p>
        ) : (
          <p className="hr-empty">
            {rosterOpen ? `Showing all ${activePeople.length}.` : `Showing ${Math.min(6, activePeople.length)} of ${activePeople.length}.`} Click a name to open that person's month.
          </p>
        )}
        {!lunchPerson && rosterView === "date" && (
          <label className="hr-date-pick">
            Date
            <input type="date" value={rosterDate} onChange={(event) => setRosterDate(event.target.value)} />
          </label>
        )}
        {!lunchPerson && rosterView === "date" ? (
        <div className="hr-history-table">
          <table className="employees-table">
            <thead>
              <tr>
                <th>Employee</th>
                <th>Check in</th>
                <th>Check out</th>
                <th>Checkout reason</th>
                <th>Working hours</th>
              </tr>
            </thead>
            <tbody>
              {shownPeople.length === 0 ? (
                <tr>
                  <td colSpan={5}>No employees for this company.</td>
                </tr>
              ) : shownPeople.map((person) => {
                const row = (rosterDate === today ? todayRows : rangeRows).find((item) => item.employee?.id === person.id && String(item.attendanceDate ?? "").slice(0, 10) === rosterDate);
                const checkOut = shownCheckOut(row);
                return (
                  <tr key={person.id}>
                    <td>
                      <button type="button" className="panel-link" onClick={() => openEmployeeMonth(person.id)}>
                        {person.fullName}
                      </button>
                      <span>
                        {person.designation || person.employeeCode || ""}
                        {person.siteVisitor ? "  Site" : ""}
                        {dutyToday.some((leave) => leave.employee?.id === person.id)
                          ? `  ${dutyToday.filter((leave) => leave.employee?.id === person.id).map((leave) =>
                            leave.leaveType === "WFH"
                              ? `Work from home  ${attendanceTime(person.id)}`
                              : dutyName(leave.leaveType),
                          ).join(", ")}`
                          : ""}
                      </span>
                    </td>
                    <td>{row?.checkInTime ? clock(row.checkInTime) : "\u2014"}</td>
                    <td>{checkOut ? clock(checkOut) : row?.checkInTime ? "Still in" : "\u2014"}</td>
                    <td>{row?.checkoutReason ? checkoutReasonLabel(row.checkoutReason) : "\u2014"}</td>
                    <td>
                      {row?.checkInTime
                        ? `${Math.floor(clockedWorkMinutes(row) / 60)}h ${clockedWorkMinutes(row) % 60}m`
                        : row?.attendanceStatus === "LEAVE" ? "Leave"
                        : row?.attendanceStatus === "WEEK_OFF" ? "Week Off"
                        : row?.attendanceStatus === "HOLIDAY" ? "Holiday"
                        : row?.attendanceStatus === "INACTIVE" ? "Inactive"
                        : "No check-in"}
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
        ) : null}
        {!lunchPerson && (rosterView === "week" || rosterView === "lastWeek") ? (
        <div className="hr-history-table">
          <table className="employees-table">
            <thead>
              <tr>
                <th>Employee</th>
                {spanDates(rosterView).map((date) => <th key={date}>{displayDate(date).slice(0, 6)}</th>)}
              </tr>
            </thead>
            <tbody>
              {shownPeople.map((person) => (
                <tr key={person.id}>
                  <td>
                    <button type="button" className="panel-link" onClick={() => openEmployeeMonth(person.id)}>{person.fullName}</button>
                  </td>
                  {spanDates(rosterView).map((date) => {
                    const row = rangeRows.find((item) => item.employee?.id === person.id && String(item.attendanceDate ?? "").slice(0, 10) === date);
                    return <td key={date}>{row?.checkInTime ? `${Math.floor(clockedWorkMinutes(row) / 60)}h ${clockedWorkMinutes(row) % 60}m` : ""}</td>;
                  })}
                </tr>
              ))}
            </tbody>
          </table>
        </div>
        ) : null}
        {!lunchPerson && rosterView === "month" ? (
        <div className="hr-history-table">
          <table className="employees-table">
            <thead>
              <tr>
                <th>Employee</th>
                <th>Days present</th>
                <th>Hours</th>
              </tr>
            </thead>
            <tbody>
              {shownPeople.map((person) => {
                const rows = rangeRows.filter((item) => item.employee?.id === person.id && item.checkInTime);
                const minutes = rows.reduce((sum, row) => sum + clockedWorkMinutes(row), 0);
                return (
                  <tr key={person.id}>
                    <td>
                      <button type="button" className="panel-link" onClick={() => openEmployeeMonth(person.id)}>{person.fullName}</button>
                    </td>
                    <td>{rows.length}</td>
                    <td>{Math.floor(minutes / 60)}h {minutes % 60}m</td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
        ) : null}
        {lunchPerson ? (
        <div className="hr-history-table">
          <table className="employees-table">
            <thead>
              <tr>
                <th>Date</th>
                <th>Check in</th>
                <th>Check out</th>
                <th>Checkout reason</th>
                <th>Working hours</th>
              </tr>
            </thead>
            <tbody>
              {personHistoryLoading && personHistory.length === 0 ? (
                <tr>
                  <td colSpan={4}>Loading {lunchPerson.fullName}'s month...</td>
                </tr>
              ) : monthDateKeys().slice().reverse().map((date) => {
                const row = personHistory.find((item) => item.attendanceDate?.slice(0, 10) === date);
                const checkOut = shownCheckOut(row);
                return (
                  <tr key={date}>
                    <td>{displayDate(date)}</td>
                    <td>{row?.checkInTime ? clock(row.checkInTime) : "\u2014"}</td>
                    <td>{checkOut ? clock(checkOut) : row?.checkInTime ? "Still in" : "\u2014"}</td>
                    <td>{row?.checkoutReason ? checkoutReasonLabel(row.checkoutReason) : "\u2014"}</td>
                    <td>
                      {row?.checkInTime
                        ? `${Math.floor(clockedWorkMinutes(row) / 60)}h ${clockedWorkMinutes(row) % 60}m`
                        : row?.attendanceStatus === "LEAVE" ? "Leave"
                        : row?.attendanceStatus === "WEEK_OFF" ? "Week Off"
                        : row?.attendanceStatus === "HOLIDAY" ? "Holiday"
                        : row?.attendanceStatus === "INACTIVE" ? "Inactive"
                        : "No check-in"}
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
        ) : null}
      </section>

    </div>
  );
}

