import { useCallback, useEffect, useRef, useState } from 'react';
import { Link, useBlocker } from 'react-router';
import { api, ApiError } from '../api/client';
import type { ConfirmResult, ImportRecord, ImportResult } from '../api/types';
import { useAuth } from '../auth/AuthContext';
import { EffectTiming } from '../components/EffectTiming';
import { FileCard } from '../components/FileCard';
import { ImportImpactPreview } from '../components/ImportImpactPreview';
import { StickyNotice } from '../components/StickyNotice';
import { formatMinute } from '../lib/format';
import { IMPORT_CANCELLED_NOTE, IMPORT_CANCELLED_TEXT, IMPORT_PENDING_NOTE, IMPORT_PENDING_TEXT } from '../lib/labels';

const MAX_BYTES = 10 * 1024 * 1024;
const NOCHANGE = '所有参数保持导入前不变，没有产生新的参数版本，也没有新增修改历史。';

/**
 * 上传 → 整体校验 → 查看影响 → 确认生效（Feature 002 计划 5.8）。
 * preview / conflict / estimate-failed 三种画面时导入记录为“未确认，未生效”，离开本页视为取消。
 */
type Phase =
  | 'idle'
  | 'picked'
  | 'validating'
  | 'done'
  | 'local-error'
  | 'preview'
  | 'conflict'
  | 'estimate-failed'
  | 'applied'
  | 'cancelled';

export const LEAVE_MESSAGE = '离开将放弃本次导入，参数不会生效';

const PENDING_PHASES: Phase[] = ['preview', 'conflict', 'estimate-failed'];

function sizeText(bytes: number) {
  return bytes >= 1024 * 1024 ? `${(bytes / 1024 / 1024).toFixed(1)} MB` : `${Math.max(1, Math.round(bytes / 1024))} KB`;
}

function download(url: string) {
  window.location.href = url;
}

function Steps({ phase, result }: { phase: Phase; result: ImportResult | null }) {
  const s: [string, string][] = [
    ['1 上传文件', ''],
    ['2 整体校验', ''],
    ['3 查看影响', ''],
    ['4 确认生效', ''],
  ];
  const set = (...cls: string[]) => cls.forEach((c, i) => (s[i][1] = c));
  if (phase === 'picked' || phase === 'idle') set('on');
  else if (phase === 'validating') set('done', 'on');
  else if (phase === 'preview' || phase === 'estimate-failed') set('done', 'done', 'on');
  else if (phase === 'conflict' || phase === 'cancelled') set('done', 'done', 'bad');
  else if (phase === 'applied') set('done', 'done', 'done', 'done');
  else if (phase === 'done' && result && result.status === 'NO_CHANGE') set('done', 'done');
  else set('done', 'bad');
  return (
    <div className="steps" aria-label="导入进度">
      {s.map(([t, c], i) => (
        <span key={t} style={{ display: 'contents' }}>
          {i > 0 && <span className="muted">›</span>}
          <span className={`st ${c}`}>{t}</span>
        </span>
      ))}
    </div>
  );
}

function RecentTable({ rows, currentId }: { rows: ImportRecord[]; currentId: number | null }) {
  return (
    <div className="table-wrap">
      <table className="grid" aria-label="最近导入">
        <thead>
          <tr>
            <th>时间</th>
            <th>文件</th>
            <th>结果</th>
          </tr>
        </thead>
        <tbody>
          {rows.map((r) => (
            <tr key={r.id}>
              <td className="wrap" style={{ minWidth: '5.5em' }}>
                {formatMinute(r.importedAt)}
                <div className="small muted">{r.importedByName}</div>
              </td>
              <td className="wrap" style={{ wordBreak: 'break-all', minWidth: '6em' }}>
                {r.fileName}
              </td>
              <td className="wrap">
                {r.status === 'APPLIED' && (
                  <>
                    <span className="tag green">成功</span> {r.dataRowCount} 行 → v{r.versionAfter}
                  </>
                )}
                {r.status === 'NO_CHANGE' && (
                  <>
                    <span className="tag gray">没有改动</span> {r.dataRowCount} 行
                  </>
                )}
                {r.status === 'REJECTED' && (
                  <>
                    <span className="tag red">未生效</span>{' '}
                    {r.rejectCode === 'ROW_ERRORS' ? `${r.errorRowCount} 行有错` : rejectShort(r.rejectCode)}
                  </>
                )}
                {r.status === 'PENDING_CONFIRM' && (
                  <>
                    <span className="tag gray">{IMPORT_PENDING_TEXT}</span>
                    <div className="small muted">{r.id === currentId ? '正在查看影响，尚未确认' : IMPORT_PENDING_NOTE}</div>
                  </>
                )}
                {r.status === 'CANCELLED' && (
                  <>
                    <span className="tag gray">{IMPORT_CANCELLED_TEXT}</span>
                    <div className="small muted">{IMPORT_CANCELLED_NOTE}</div>
                  </>
                )}
              </td>
            </tr>
          ))}
          {rows.length === 0 && (
            <tr>
              <td colSpan={3} className="muted center">
                还没有导入记录
              </td>
            </tr>
          )}
        </tbody>
      </table>
    </div>
  );
}

function rejectShort(code: string | null) {
  switch (code) {
    case 'UNSUPPORTED_TYPE':
      return '文件类型不支持';
    case 'EMPTY':
      return '没有数据行';
    case 'MISSING_COLUMNS':
      return '缺少必需的列';
    case 'TOO_LARGE':
    case 'TOO_MANY_ROWS':
      return '超过上限';
    case 'UNREADABLE':
      return '文件无法读取';
    default:
      return '';
  }
}

export function ImportPage() {
  const { setVersion } = useAuth();
  const inputRef = useRef<HTMLInputElement>(null);
  const [file, setFile] = useState<File | null>(null);
  const [phase, setPhase] = useState<Phase>('idle');
  const [result, setResult] = useState<ImportResult | null>(null);
  const [localError, setLocalError] = useState<string | null>(null);
  const [recent, setRecent] = useState<ImportRecord[]>([]);
  const [applied, setApplied] = useState<ConfirmResult | null>(null);
  const [appliedNotice, setAppliedNotice] = useState(true);
  const [conflict, setConflict] = useState<{ previewVersion: number; currentVersion: number } | null>(null);
  const [actionError, setActionError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const pending = PENDING_PHASES.includes(phase);

  // 离开询问（FR-015、计划 5.8；按产品负责人决定 DC-HT-DLV-20261221-BB2517EB95F2-0002）：
  // 站内跳转用浏览器自带确认框显示规定文字；关闭、刷新、地址栏跳转由浏览器弹出自带的离开询问。离开不发请求。
  const blocker = useBlocker(pending);
  useEffect(() => {
    if (blocker.state !== 'blocked') return;
    if (window.confirm(LEAVE_MESSAGE)) blocker.proceed();
    else blocker.reset();
  }, [blocker]);
  useEffect(() => {
    if (!pending) return;
    const onBeforeUnload = (e: BeforeUnloadEvent) => {
      e.preventDefault();
      e.returnValue = LEAVE_MESSAGE;
    };
    window.addEventListener('beforeunload', onBeforeUnload);
    return () => window.removeEventListener('beforeunload', onBeforeUnload);
  }, [pending]);

  const loadRecent = useCallback(() => {
    api<ImportRecord[]>('/api/param-imports?limit=10')
      .then(setRecent)
      .catch(() => {});
  }, []);

  useEffect(() => loadRecent(), [loadRecent]);

  function reset() {
    setFile(null);
    setResult(null);
    setLocalError(null);
    setApplied(null);
    setConflict(null);
    setActionError(null);
    setPhase('idle');
    if (inputRef.current) inputRef.current.value = '';
  }

  function pick(f: File | undefined) {
    setResult(null);
    setLocalError(null);
    if (!f) {
      setFile(null);
      setPhase('idle');
      return;
    }
    setFile(f);
    setPhase('picked');
  }

  async function start() {
    if (!file) return;
    if (!/\.(xlsx|csv)$/i.test(file.name)) {
      setLocalError('文件类型不支持。只能上传 .xlsx 或 .csv 文件（不支持 .xls、.txt 等）。');
      setPhase('local-error');
      return;
    }
    if (file.size > MAX_BYTES) {
      setLocalError('文件超过上限：文件大小不能超过 10 MB。');
      setPhase('local-error');
      return;
    }
    setPhase('validating');
    const form = new FormData();
    form.append('file', file);
    try {
      const r = await api<ImportResult>('/api/param-imports', { method: 'POST', body: form });
      show(r);
    } catch (e) {
      if (e instanceof ApiError && e.status === 401) return;
      setLocalError(e instanceof ApiError ? e.message : '系统暂时无法完成操作，请稍后重试');
      setPhase('local-error');
    } finally {
      loadRecent();
    }
  }

  /** 按上传或重新查看影响的结果切换画面。 */
  function show(r: ImportResult) {
    setResult(r);
    setActionError(null);
    if (r.status === 'PENDING_CONFIRM') {
      setPhase(r.preview ? 'preview' : 'estimate-failed');
    } else {
      setPhase('done');
    }
  }

  async function confirmImport() {
    if (!result?.preview) return;
    setBusy(true);
    setActionError(null);
    try {
      const c = await api<ConfirmResult>(`/api/param-previews/${encodeURIComponent(result.preview.previewId)}/confirmation`, { method: 'POST' });
      setApplied(c);
      setAppliedNotice(true);
      setVersion(c.versionAfter);
      setPhase('applied');
      window.scrollTo(0, 0);
    } catch (e) {
      if (e instanceof ApiError && e.code === 'PARAM_VERSION_CHANGED') {
        const b = e.body as { previewVersion?: number; currentVersion?: number };
        setConflict({ previewVersion: b.previewVersion ?? result.preview.baseVersion, currentVersion: b.currentVersion ?? result.preview.baseVersion });
        setVersion(b.currentVersion ?? result.preview.baseVersion);
        setPhase('conflict');
        window.scrollTo(0, 0);
      } else if (!(e instanceof ApiError && e.status === 401)) {
        setActionError(e instanceof ApiError ? e.message : '系统暂时无法完成操作，请稍后重试');
      }
    } finally {
      setBusy(false);
      loadRecent();
    }
  }

  /** 重新查看影响 / 估算失败后重试：同一份已上传文件，不必重新选择（R5）。 */
  async function rePreview() {
    if (!result) return;
    setBusy(true);
    setActionError(null);
    try {
      const r = await api<ImportResult>(`/api/param-imports/${result.id}/impact-preview`, { method: 'POST' });
      setConflict(null);
      show(r);
    } catch (e) {
      if (!(e instanceof ApiError && e.status === 401)) {
        setActionError(e instanceof ApiError ? e.message : '系统暂时无法完成操作，请稍后重试');
      }
    } finally {
      setBusy(false);
      loadRecent();
    }
  }

  async function cancelImport() {
    if (!result) return;
    setBusy(true);
    setActionError(null);
    try {
      await api<ImportRecord>(`/api/param-imports/${result.id}/cancellation`, { method: 'POST' });
      setPhase('cancelled');
    } catch (e) {
      if (!(e instanceof ApiError && e.status === 401)) {
        setActionError(e instanceof ApiError ? e.message : '系统暂时无法完成操作，请稍后重试');
      }
    } finally {
      setBusy(false);
      loadRecent();
    }
  }

  const showUpload = phase === 'idle' || phase === 'picked';
  const wide = phase === 'preview' || phase === 'conflict' || phase === 'applied';
  const pendingInfo = result
    ? [result.dataRowCount != null ? `${result.dataRowCount} 行数据` : null, `${formatMinute(result.importedAt)} 上传`, result.importedByName]
        .filter(Boolean)
        .join(' · ')
    : '';
  const baseVersion = result?.preview?.baseVersion ?? result?.versionBefore;
  const fileInfo = file ? sizeText(file.size) : '';

  return (
    <>
      <div className="page-head">
        <div>
          <h1>参数导入</h1>
          <div className="muted">
            上传 Excel（.xlsx）或 CSV 文件批量设置参数。系统先整体校验：全部通过后先显示这次导入的影响，确认后才一次生效；有任何一行出错，所有参数保持导入前不变。
          </div>
        </div>
        <div className="actions">
          <Link className="btn" to="/params">
            返回计划参数
          </Link>
        </div>
      </div>
      <div className={wide ? 'two-col wide-col' : 'two-col'}>
        <div>
          <Steps phase={phase} result={result} />
          {showUpload && (
            <div className="card">
              <div className="drop">
                <div className="big">选择要导入的文件</div>
                <div className="small" style={{ marginBottom: 12 }}>
                  支持 .xlsx、.csv，单个文件不超过 10 MB、5,000 行数据
                </div>
                <div className="file-pick">
                  <input
                    id="import-file"
                    ref={inputRef}
                    className="sr-only"
                    type="file"
                    accept=".xlsx,.csv"
                    onChange={(e) => pick(e.target.files?.[0])}
                  />
                  <label className="btn" htmlFor="import-file">
                    选择文件
                  </label>
                  <span className="small muted">{file ? file.name : '还没有选择文件'}</span>
                </div>
              </div>
              {file && (
                <div style={{ marginTop: 12 }}>
                  <FileCard name={file.name} info={fileInfo} />
                </div>
              )}
              <div style={{ marginTop: 12 }}>
                <button className="btn primary" type="button" disabled={!file} onClick={() => void start()}>
                  开始校验并导入
                </button>
              </div>
            </div>
          )}

          {phase === 'validating' && file && (
            <div className="card">
              <FileCard name={file.name} info={fileInfo} />
              <div style={{ marginTop: 14 }} role="status">
                <span className="spin" />
                正在整体校验并估算影响，请稍候……参数不会有任何变化。
              </div>
            </div>
          )}

          {phase === 'local-error' && file && (
            <div className="card">
              <div className="alert error" role="alert">
                <b>导入未生效：</b>
                {localError}
                {NOCHANGE}
              </div>
              <FileCard name={file.name} info={fileInfo} />
            </div>
          )}

          {phase === 'done' && result && <ResultView result={result} file={file} onReset={reset} />}

          {phase === 'preview' && result?.preview && (
            <ImportImpactPreview
              preview={result.preview}
              importedAt={result.importedAt}
              importedByName={result.importedByName}
              busy={busy}
              error={actionError}
              onConfirm={() => void confirmImport()}
              onCancel={() => void cancelImport()}
            />
          )}

          {phase === 'estimate-failed' && result && (
            <div className="card">
              <div className="alert error" role="alert">
                <b>暂时无法估算这次导入的影响，参数没有生效。</b>文件已通过整体校验。请稍后重试；如果一直失败，请联系系统管理员。离开本页视为取消。
              </div>
              <FileCard name={result.fileName} info={pendingInfo} />
              {actionError && (
                <div className="alert error" role="alert" style={{ marginTop: 12 }}>
                  {actionError}
                </div>
              )}
              <div style={{ marginTop: 14, display: 'flex', gap: 8 }}>
                <button className="btn primary" type="button" disabled={busy} onClick={() => void rePreview()}>
                  重试
                </button>
                <button className="btn" type="button" disabled={busy} onClick={() => void cancelImport()}>
                  取消导入
                </button>
              </div>
            </div>
          )}

          {phase === 'conflict' && result && conflict && (
            <div className="card">
              <div className="alert error" role="alert">
                <b>参数已被他人修改，请重新查看影响后再保存。</b>
                <br />
                你查看影响时参数版本是 v{conflict.previewVersion}，现在是 v{conflict.currentVersion}。本次导入没有生效：参数、修改历史都没有因为这个文件改变。离开本页视为取消。
              </div>
              <FileCard name={result.fileName} info={pendingInfo} />
              {actionError && (
                <div className="alert error" role="alert" style={{ marginTop: 12 }}>
                  {actionError}
                </div>
              )}
              <div style={{ marginTop: 14, display: 'flex', gap: 8 }}>
                <button className="btn primary" type="button" disabled={busy} onClick={() => void rePreview()}>
                  重新查看影响
                </button>
                <button className="btn" type="button" disabled={busy} onClick={() => void cancelImport()}>
                  取消导入
                </button>
              </div>
            </div>
          )}

          {phase === 'applied' && applied && result && (
            <div className="card">
              {appliedNotice ? (
                <StickyNotice onClose={() => setAppliedNotice(false)}>
                  <b>导入成功，已一次生效。</b>参数版本 v{applied.versionBefore} → <b>v{applied.versionAfter}</b>。
                  <EffectTiming timing={applied.timing} mode="saved" />
                </StickyNotice>
              ) : null}
              <FileCard name={result.fileName} info={pendingInfo} />
              <div className="stats" style={{ margin: '16px 0 6px' }}>
                <div className="s">
                  <div className="k">文件行数</div>
                  <div className="v">{applied.importRecord?.dataRowCount}</div>
                </div>
                <div className="s">
                  <div className="k">新建参数</div>
                  <div className="v">{applied.importRecord?.createdCount}</div>
                  <div className="small muted">原来缺少参数</div>
                </div>
                <div className="s">
                  <div className="k">修改参数</div>
                  <div className="v">{applied.importRecord?.updatedCount}</div>
                </div>
                <div className="s">
                  <div className="k">与现值相同</div>
                  <div className="v">{applied.importRecord?.unchangedCount}</div>
                  <div className="small muted">不记历史</div>
                </div>
              </div>
              <div className="small" style={{ margin: '8px 0 12px' }}>
                {applied.revisionCount} 个门店商品的修改历史各新增一条，来源记为“导入：{result.fileName} 第 N 行”，首次用上的批次暂为“尚未被计算批次使用”。
              </div>
              <div style={{ display: 'flex', gap: 8 }}>
                <Link className="btn primary" to="/params">
                  去计划参数查看
                </Link>
                <button className="btn" type="button" onClick={reset}>
                  再导入一个文件
                </button>
              </div>
            </div>
          )}

          {phase === 'cancelled' && result && (
            <div className="card">
              <div className="alert info" role="status">
                <b>已取消导入。</b>
                {NOCHANGE}参数版本仍为 v{baseVersion}。
              </div>
              <FileCard name={result.fileName} info={pendingInfo} />
            </div>
          )}

          {(phase === 'local-error' || phase === 'cancelled' || (phase === 'done' && result?.status === 'REJECTED')) && (
            <button className="btn primary" type="button" onClick={reset}>
              重新选择文件
            </button>
          )}
          {phase === 'done' && result?.status === 'NO_CHANGE' && (
            <button className="btn" type="button" onClick={reset}>
              再导入一个文件
            </button>
          )}
        </div>
        <div className="side">
          <div className="card">
            <h2>文件格式</h2>
            <div className="small" style={{ lineHeight: 1.9 }}>
              第一行为表头，必须包含以下 5 列（列的顺序不限，多出来的列会被忽略）：
              <table className="grid" style={{ margin: '6px 0 10px' }}>
                <thead>
                  <tr>
                    <th>列名</th>
                    <th>要求</th>
                  </tr>
                </thead>
                <tbody>
                  <tr>
                    <td>门店编码</td>
                    <td>系统中已有的门店，如 S001</td>
                  </tr>
                  <tr>
                    <td>商品编码</td>
                    <td>系统中已有的商品，如 P004</td>
                  </tr>
                  <tr>
                    <td>安全库存天数</td>
                    <td>0～60 的整数</td>
                  </tr>
                  <tr>
                    <td>补货周期</td>
                    <td>1～30 的整数</td>
                  </tr>
                  <tr>
                    <td>最小起订量</td>
                    <td>不小于 0 的整数</td>
                  </tr>
                </tbody>
              </table>
              · 文件中出现的门店商品新增或覆盖参数，没出现的保持不变。
              <br />· 同一门店商品在文件中出现多次算错误。
              <br />· 校验通过后先显示影响预览，确认导入后参数版本加一；已经开始的计算批次仍按它开始时的版本计算。
            </div>
            <div style={{ marginTop: 10, display: 'flex', gap: 8, flexWrap: 'wrap' }}>
              <button className="btn sm" type="button" onClick={() => download('/api/param-imports/templates/xlsx')}>
                下载 .xlsx 模板
              </button>
              <button className="btn sm" type="button" onClick={() => download('/api/param-imports/templates/csv')}>
                下载 .csv 模板
              </button>
            </div>
          </div>
          <div className="card">
            <h2>最近导入</h2>
            <RecentTable rows={recent} currentId={pending && result ? result.id : null} />
          </div>
        </div>
      </div>
    </>
  );
}

function ResultView({ result: r, file, onReset }: { result: ImportResult; file: File | null; onReset: () => void }) {
  const info = [r.dataRowCount != null ? `${r.dataRowCount} 行数据` : null, `${formatMinute(r.importedAt)} 上传`, r.importedByName]
    .filter(Boolean)
    .join(' · ');
  if (r.status === 'APPLIED') {
    return (
      <div className="card">
        <div className="alert success" role="status">
          <b>导入成功，已一次生效。</b>参数版本 v{r.versionBefore} → <b>v{r.versionAfter}</b>。之后开始的计算批次使用 v{r.versionAfter}。
        </div>
        <FileCard name={r.fileName} info={info} />
        <div className="stats" style={{ margin: '16px 0 6px' }}>
          <div className="s">
            <div className="k">文件行数</div>
            <div className="v">{r.dataRowCount}</div>
          </div>
          <div className="s">
            <div className="k">新建参数</div>
            <div className="v">{r.createdCount}</div>
            <div className="small muted">原来缺少参数</div>
          </div>
          <div className="s">
            <div className="k">修改参数</div>
            <div className="v">{r.updatedCount}</div>
          </div>
          <div className="s">
            <div className="k">与现值相同</div>
            <div className="v">{r.unchangedCount}</div>
            <div className="small muted">不记历史</div>
          </div>
        </div>
        <div className="small" style={{ margin: '8px 0' }}>
          {(r.createdCount ?? 0) + (r.updatedCount ?? 0)} 个门店商品的修改历史各新增一条，来源记为“导入：{r.fileName} 第 N 行”。
        </div>
        <div style={{ display: 'flex', gap: 8 }}>
          <Link className="btn primary" to="/params">
            去计划参数查看
          </Link>
          <button className="btn" type="button" onClick={onReset}>
            再导入一个文件
          </button>
        </div>
      </div>
    );
  }
  if (r.status === 'NO_CHANGE') {
    return (
      <div className="card">
        <div className="alert warn" role="status">
          <b>没有改动：</b>文件中的 {r.dataRowCount} 行都与现值相同。参数版本仍为 v{r.versionBefore}，没有新增修改历史。
        </div>
        <FileCard name={r.fileName} info={info} />
      </div>
    );
  }
  const rowErrors = r.rejectCode === 'ROW_ERRORS';
  return (
    <div className="card">
      <div className="alert error" role="alert">
        <b>导入未生效：</b>
        {rowErrors ? (
          <>
            {r.dataRowCount} 行中有 <b>{r.errorRowCount} 行</b>不合规，共 <b>{r.errorCount} 个错误</b>（已全部列出）。{NOCHANGE}
            请修改文件后重新上传。
          </>
        ) : (
          <>
            {r.message}。{NOCHANGE}
          </>
        )}
      </div>
      <FileCard name={r.fileName} info={file && !rowErrors ? sizeText(file.size) : info} />
      {rowErrors && r.errors && (
        <>
          <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', margin: '14px 0 8px' }}>
            <b>错误清单</b>
            <button className="btn sm" type="button" onClick={() => download(`/api/param-imports/${r.id}/errors.xlsx`)}>
              下载错误清单
            </button>
          </div>
          <div className="table-wrap">
            <table className="grid" aria-label="错误清单">
              <thead>
                <tr>
                  <th className="num">行号</th>
                  <th>门店编码</th>
                  <th>商品编码</th>
                  <th>出错的列</th>
                  <th>原因</th>
                </tr>
              </thead>
              <tbody>
                {r.errors.map((e, i) => (
                  <tr key={i}>
                    <td className="num">{e.rowNo}</td>
                    <td>{e.storeCode || '—'}</td>
                    <td>{e.productCode || '—'}</td>
                    <td>{e.column}</td>
                    <td className="wrap err-text">{e.reason}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          <div className="small muted" style={{ marginTop: 8 }}>
            行号按文件中的行计算，表头为第 1 行。
          </div>
        </>
      )}
    </div>
  );
}
