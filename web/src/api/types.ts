export interface Page<T> {
  items: T[];
  total: number;
  page: number;
  size: number;
}

export interface Store {
  code: string;
  name: string;
}

export interface ParamItem {
  storeCode: string;
  storeName: string;
  productCode: string;
  productName: string;
  missing: boolean;
  safetyDays: number | null;
  cycleDays: number | null;
  moq: number | null;
  lastVersionNo: number | null;
  updatedByName: string | null;
  updatedAt: string | null;
}

export interface VersionInfo {
  versionNo: number;
  createdAt: string | null;
  createdByName: string | null;
  sourceType: string | null;
  sourceSummary: string | null;
}

export interface ParamSummary {
  currentVersion: VersionInfo;
  totalCount: number;
  configuredCount: number;
  missingCount: number;
}

export interface SaveResult {
  changed: boolean;
  versionBefore: number;
  versionAfter: number;
  item: ParamItem;
}

export interface HistoryValues {
  safetyDays: number;
  cycleDays: number;
  moq: number;
}

export interface HistoryEntry {
  changedAt: string;
  changedByName: string;
  sourceType: 'SINGLE' | 'IMPORT';
  importFileName: string | null;
  importRowNo: number | null;
  versionNo: number;
  before: HistoryValues | null;
  after: HistoryValues;
}

export const SOURCE_LABEL: Record<string, string> = {
  SEED: '预置参数',
  SINGLE: '单条保存',
  IMPORT: '导入',
  TEST_RESET: '测试恢复',
};

export interface ImportErrorItem {
  rowNo: number;
  storeCode: string | null;
  productCode: string | null;
  column: string;
  reason: string;
  rawValue: string | null;
}

export interface ImportResult {
  id: number;
  fileName: string;
  status: 'APPLIED' | 'NO_CHANGE' | 'REJECTED';
  rejectCode: string | null;
  message: string;
  missingColumns: string[] | null;
  limit: { name: string; max: string } | null;
  dataRowCount: number | null;
  errorRowCount: number | null;
  errorCount: number | null;
  errors: ImportErrorItem[] | null;
  createdCount: number | null;
  updatedCount: number | null;
  unchangedCount: number | null;
  versionBefore: number;
  versionAfter: number;
  importedAt: string;
  importedByName: string;
}

export interface ImportRecord {
  id: number;
  importedAt: string;
  importedByName: string;
  fileName: string;
  status: 'APPLIED' | 'NO_CHANGE' | 'REJECTED';
  versionAfter: number | null;
  errorRowCount: number | null;
  rejectCode: string | null;
  dataRowCount: number | null;
}

export interface Batch {
  batchNo: string;
  triggerType: 'SCHEDULED' | 'MANUAL';
  triggeredByName: string | null;
  status: 'QUEUED' | 'RUNNING' | 'SUCCEEDED' | 'FAILED' | 'SKIPPED';
  startedAt: string;
  completedAt: string | null;
  paramVersionNo: number | null;
  missingParamCount: number | null;
  suggestionCount: number | null;
  failureReason: string | null;
  skippedNote: string | null;
}

export interface BatchPage extends Page<Batch> {
  active: Batch | null;
}

export interface TriggerPreview {
  currentParamVersion: number;
  participatingCount: number;
  missingParamCount: number;
  active: Batch | null;
}

export interface ScheduleInfo {
  registered: boolean;
  enabled: boolean;
  cron: string | null;
  nextTriggerAt: string | null;
  description: string;
}

export interface Suggestion {
  id: number;
  batchNo: string;
  storeCode: string;
  storeName: string;
  productCode: string;
  productName: string;
  currentStock: number;
  forecastFrom: string;
  forecastTo: string;
  forecastSum: number;
  avgDailyDemand: string;
  safetyDays: number;
  cycleDays: number;
  moq: number;
  suggestedStock: number;
  suggestedQty: number;
  moqApplied: boolean;
  adjustedQty: number | null;
  status: 'PENDING' | 'ADJUSTED' | 'CONFIRMED';
  confirmedQty: number | null;
  confirmedByName: string | null;
  confirmedAt: string | null;
}

export interface SuccessfulBatch {
  batchNo: string;
  triggerType: 'SCHEDULED' | 'MANUAL';
  triggeredByName: string | null;
  startedAt: string;
  completedAt: string | null;
  paramVersionNo: number;
  latest: boolean;
}

export interface SuggestionOverview {
  batch: {
    batchNo: string;
    triggerType: 'SCHEDULED' | 'MANUAL';
    triggeredByName: string | null;
    startedAt: string;
    completedAt: string | null;
    paramVersionNo: number;
    missingParamCount: number;
    suggestionCount: number;
    needReplenishCount: number;
    pendingCount: number;
    adjustedCount: number;
    confirmedCount: number;
  } | null;
  editable: boolean;
  latestBatchNo: string | null;
}

export interface AdjustmentLog {
  adjustments: { adjustedAt: string; adjustedByName: string; beforeQty: number; afterQty: number }[];
  confirmedByName: string | null;
  confirmedAt: string | null;
}

export interface ExportCreated {
  exportId: string;
  fileName: string;
  rowCount: number;
  batchNo: string;
  paramVersionNo: number;
  filtersText: string;
  createdAt: string;
  expiresAt: string;
  downloadPath: string;
}

export interface ExportInfo {
  exportId: string;
  fileName: string;
  rowCount: number;
  createdAt: string;
  expiresAt: string;
  expired: boolean;
}
