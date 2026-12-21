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

export interface ParamValues {
  safetyDays: number;
  cycleDays: number;
  moq: number;
}

/** 对比批次 = 预览时最近一个成功批次。 */
export interface CompareBatch {
  batchNo: string;
  paramVersionNo: number;
  calcDate: string;
}

export type SuggestionStatusCode = 'PENDING' | 'ADJUSTED' | 'CONFIRMED';

/** 一个门店商品的影响（BR-2、BR-3）。 */
export interface ImpactItem {
  storeCode: string;
  storeName: string;
  productCode: string;
  productName: string;
  rowNo: number | null;
  before: ParamValues | null;
  after: ParamValues;
  inBatch: boolean;
  batchParams: ParamValues | null;
  currentStock: number | null;
  suggestedStockBefore: number | null;
  suggestedStockAfter: number | null;
  qtyBefore: number | null;
  qtyAfter: number | null;
  qtyDiff: number | null;
  qtyChanged: boolean;
  suggestionStatus: SuggestionStatusCode | null;
}

/** 与计算的先后（FR-018）。 */
export interface EffectTiming {
  currentVersion: number;
  nextVersion: number | null;
  activeBatch: { batchNo: string; status: 'QUEUED' | 'RUNNING'; paramVersionNo: number } | null;
  schedule: { available: boolean; nextTriggerAt: string | null; description: string };
}

export interface SinglePreview {
  previewId: string;
  kind: 'SINGLE';
  baseVersion: number;
  createdAt: string;
  item: ImpactItem;
  compareBatch: CompareBatch | null;
  impact: { changedCount: number; newlyIncludedCount: number } | null;
  timing: EffectTiming;
}

export interface SinglePreviewResult {
  changed: boolean;
  currentVersion: number;
  item: ParamItem;
  preview: SinglePreview | null;
}

export interface CodeCount {
  code: string;
  name: string;
  count: number;
}

export interface ImportPreview {
  previewId: string;
  kind: 'IMPORT';
  baseVersion: number;
  createdAt: string;
  importId: number;
  fileName: string;
  dataRowCount: number;
  updatedCount: number;
  createdCount: number;
  unchangedCount: number;
  revisionCount: number;
  compareBatch: CompareBatch | null;
  impact: {
    changedCount: number;
    newlyIncludedCount: number;
    unchangedQtyCount: number;
    qtyBeforeTotal: number;
    qtyAfterTotal: number;
    qtyDiffTotal: number;
    confirmedCount: number;
  } | null;
  stores: CodeCount[];
  products: CodeCount[];
  timing: EffectTiming;
}

export interface ConfirmResult {
  previewId: string;
  kind: 'SINGLE' | 'IMPORT';
  versionBefore: number;
  versionAfter: number;
  revisionCount: number;
  item: ParamItem | null;
  importRecord: {
    id: number;
    fileName: string;
    dataRowCount: number;
    createdCount: number;
    updatedCount: number;
    unchangedCount: number;
  } | null;
  timing: EffectTiming;
  duplicate: boolean;
}

/** 修改首次被哪个批次用上（BR-6）。 */
export interface FirstUse {
  kind: 'USED' | 'NOT_YET_USED' | 'SUPERSEDED';
  batchNo: string | null;
  batchStatus: 'QUEUED' | 'RUNNING' | 'SUCCEEDED' | 'FAILED' | null;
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
  firstUse: FirstUse;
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
  status: 'APPLIED' | 'NO_CHANGE' | 'REJECTED' | 'PENDING_CONFIRM';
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
  preview: ImportPreview | null;
  estimateFailed: boolean;
}

export interface ImportRecord {
  id: number;
  importedAt: string;
  importedByName: string;
  fileName: string;
  status: 'APPLIED' | 'NO_CHANGE' | 'REJECTED' | 'PENDING_CONFIRM' | 'CANCELLED';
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
  review: ReviewInfo | null;
}

/** “参数已变，建议复核”的说明（R10）。 */
export interface ReviewInfo {
  batchParamVersion: number;
  latestChange: {
    versionNo: number;
    changedAt: string;
    changedByName: string;
    sourceType: 'SINGLE' | 'IMPORT';
    importFileName: string | null;
    importRowNo: number | null;
  };
  currentSameAsBatch: boolean;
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
    reviewCount: number | null;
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
