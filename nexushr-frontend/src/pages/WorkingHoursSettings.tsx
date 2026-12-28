import { useCallback, useEffect, useState } from "react";
import {
  getWorkingHoursSettings,
  updateWorkingHoursSettings,
  getEmployees,
  getEmployeeWorkingHoursSettings,
  updateEmployeeWorkingHoursSettings,
  deleteEmployeeWorkingHoursSettings,
  type WorkingHoursSettings as Settings,
  type EmployeeResponse,
} from "../api";
import type { WorkspaceCompany } from "../utils/workspace";
import "./WorkingHoursSettings.css";

interface Props {
  companyCode: WorkspaceCompany;
  role: string;
}

export default function WorkingHoursSettings({ companyCode, role }: Props) {
  const isHR = role === "HR";
  const canView = ["HR", "ADMIN", "SUPER_ADMIN"].includes(role);

  const [settings, setSettings] = useState<Settings | null>(null);
  const [employees, setEmployees] = useState<EmployeeResponse[]>([]);
  const [employeeId, setEmployeeId] = useState("");
  const [isOverride, setIsOverride] = useState(false);
  const [shiftStart, setShiftStart] = useState("09:30");
  const [arrivalBufferEnd, setArrivalBufferEnd] = useState("10:15");
  const [dailyRequiredMinutes, setDailyRequiredMinutes] = useState(540);
  const [flexibleLunch, setFlexibleLunch] = useState(true);
  const [loading, setLoading] = useState(true);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState("");
  const [success, setSuccess] = useState("");

  const companyName = companyCode === "GORLE" ? "Gorle Group" : "CYOND";

  const applySettings = (result: {
    shiftStart: string;
    arrivalBufferEnd: string;
    dailyRequiredMinutes: number;
    flexibleLunch: boolean;
  }) => {
    setShiftStart(result.shiftStart.slice(0, 5));
    setArrivalBufferEnd(result.arrivalBufferEnd.slice(0, 5));
    setDailyRequiredMinutes(result.dailyRequiredMinutes);
    setFlexibleLunch(result.flexibleLunch);
  };

  const loadCompanySettings = useCallback(async () => {
    setLoading(true);
    setError("");
    setSuccess("");
    setEmployeeId("");
    setIsOverride(false);

    try {
      const result = await getWorkingHoursSettings(companyCode);
      setSettings(result);
      applySettings(result);
    } catch (err) {
      setSettings(null);
      setError(err instanceof Error ? err.message : "Unable to load settings.");
    } finally {
      setLoading(false);
    }
  }, [companyCode]);

  useEffect(() => {
    void loadCompanySettings();
  }, [loadCompanySettings]);

  useEffect(() => {
    if (!isHR) return;
    let cancelled = false;

    getEmployees()
      .then((result) => {
        if (!cancelled) {
          setEmployees(result.filter(
            (employee) =>
              employee.active &&
              employee.companyCode?.toUpperCase() === companyCode,
          ));
        }
      })
      .catch((err) => {
        if (!cancelled) {
          setError(err instanceof Error ? err.message : "Unable to load employees.");
        }
      });

    return () => { cancelled = true; };
  }, [companyCode, isHR]);

  async function handleEmployeeChange(id: string) {
    setEmployeeId(id);
    setError("");
    setSuccess("");

    if (!id) {
      if (settings) applySettings(settings);
      setIsOverride(false);
      return;
    }

    setLoading(true);
    try {
      const result = await getEmployeeWorkingHoursSettings(Number(id));
      applySettings(result);
      setIsOverride(result.employeeOverride);
    } catch (err) {
      setError(err instanceof Error ? err.message : "Unable to load employee settings.");
    } finally {
      setLoading(false);
    }
  }

  async function handleSave(event: React.FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setError("");
    setSuccess("");

    if (arrivalBufferEnd <= shiftStart) {
      setError("Arrival buffer end must be later than shift start.");
      return;
    }
    if (dailyRequiredMinutes < 1 || dailyRequiredMinutes > 1440) {
      setError("Daily duration must be between 1 and 1440 minutes.");
      return;
    }

    setSaving(true);
    try {
      const values = {
        shiftStart,
        arrivalBufferEnd,
        dailyRequiredMinutes,
        flexibleLunch,
      };

      if (employeeId) {
        const result = await updateEmployeeWorkingHoursSettings(
          Number(employeeId),
          values,
        );
        applySettings(result);
        setIsOverride(true);
        setSuccess("Employee working hours saved successfully.");
      } else {
        const result = await updateWorkingHoursSettings(companyCode, values);
        setSettings(result);
        applySettings(result);
        setSuccess("Company working hours saved successfully.");
      }
    } catch (err) {
      setError(err instanceof Error ? err.message : "Unable to save settings.");
    } finally {
      setSaving(false);
    }
  }

  async function resetEmployeeSettings() {
    if (!employeeId) return;
    setSaving(true);
    setError("");
    setSuccess("");

    try {
      await deleteEmployeeWorkingHoursSettings(Number(employeeId));
      const result = await getEmployeeWorkingHoursSettings(Number(employeeId));
      applySettings(result);
      setIsOverride(false);
      setSuccess("Employee settings reset to company defaults.");
    } catch (err) {
      setError(err instanceof Error ? err.message : "Unable to reset settings.");
    } finally {
      setSaving(false);
    }
  }

  if (!canView) {
    return <div className="working-hours-card">You do not have permission to view these settings.</div>;
  }

  return (
    <div className="working-hours-page">
      <div className="working-hours-heading">
        <div>
          <span className="working-hours-eyebrow">HR configuration</span>
          <h1>Working Hours Settings</h1>
          <p>Manage working schedules for {companyName}.</p>
        </div>
        <span className="working-hours-company">{companyName}</span>
      </div>

      {isHR && (
        <div className="working-hours-card">
          <label>
            <span>Select existing employee</span>
            <select
              value={employeeId}
              onChange={(event) => void handleEmployeeChange(event.target.value)}
              disabled={loading || saving}
            >
              <option value="">Company default settings</option>
              {employees.map((employee) => (
                <option key={employee.id} value={employee.id}>
                  {employee.employeeCode} - {employee.fullName}
                </option>
              ))}
            </select>
          </label>
          <small>Employees are loaded from the existing company employee records.</small>
        </div>
      )}

      {loading ? (
        <div className="working-hours-card">Loading settings...</div>
      ) : (
        <form className="working-hours-card" onSubmit={handleSave}>
          <div className="working-hours-card-heading">
            <div>
              <h2>{employeeId ? "Employee daily schedule" : "Company daily schedule"}</h2>
              <p>
                {employeeId
                  ? "Employee settings override company defaults."
                  : `These settings apply to ${companyName}.`}
              </p>
            </div>
            <span className={isHR ? "settings-editable" : "settings-readonly"}>
              {isHR ? "Editable" : "View only"}
            </span>
          </div>

          {employeeId && (
            <div className="working-hours-note">
              <strong>{isOverride ? "Individual override active" : "Using company defaults"}</strong>
              <p>
                {isOverride
                  ? "These settings are saved specifically for this employee."
                  : "No individual override exists. The company schedule applies."}
              </p>
            </div>
          )}

          <div className="working-hours-grid">
            <label>
              <span>Shift start time</span>
              <input type="time" value={shiftStart}
                onChange={(e) => setShiftStart(e.target.value)}
                disabled={!isHR || saving} required />
              <small>Default: 09:30 AM</small>
            </label>
            <label>
              <span>Arrival buffer ends</span>
              <input type="time" value={arrivalBufferEnd}
                onChange={(e) => setArrivalBufferEnd(e.target.value)}
                disabled={!isHR || saving} required />
              <small>Default: 10:15 AM</small>
            </label>
            <label>
              <span>Required daily duration (minutes)</span>
              <input type="number" min={1} max={1440}
                value={dailyRequiredMinutes}
                onChange={(e) => setDailyRequiredMinutes(Number(e.target.value))}
                disabled={!isHR || saving} required />
              <small>{Math.floor(dailyRequiredMinutes / 60)} hours {dailyRequiredMinutes % 60} minutes</small>
            </label>
          </div>

          <div className="working-hours-lunch">
            <div>
              <strong>Flexible lunch</strong>
              <p>Lunch is included within the required daily attendance duration.</p>
            </div>
            <label className="working-hours-toggle">
              <input type="checkbox" checked={flexibleLunch}
                onChange={(e) => setFlexibleLunch(e.target.checked)}
                disabled={!isHR || saving} />
              <span>Enabled</span>
            </label>
          </div>

          <div className="working-hours-note">
            <strong>Attendance rule</strong>
            <p>Employees must check out manually. Completing the required duration does not automatically check out an employee.</p>
          </div>

          {error && <div className="working-hours-error">{error}</div>}
          {success && <div className="working-hours-success">{success}</div>}

          {isHR && (
            <div className="working-hours-actions">
              <button type="submit" disabled={saving}>
                {saving ? "Saving..." : employeeId ? "Save employee settings" : "Save company settings"}
              </button>
              {employeeId && isOverride && (
                <button type="button" onClick={() => void resetEmployeeSettings()} disabled={saving}>
                  Reset to company defaults
                </button>
              )}
            </div>
          )}
        </form>
      )}
    </div>
  );
}