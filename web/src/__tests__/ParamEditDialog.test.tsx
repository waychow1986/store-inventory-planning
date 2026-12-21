import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router';
import { ParamEditDialog } from '../components/ParamEditDialog';
import type { ParamItem, SinglePreview } from '../api/types';

const item: ParamItem = {
  storeCode: 'S001', storeName: '上海徐汇店', productCode: 'P004', productName: '鸡蛋 30枚', missing: false,
  safetyDays: 5, cycleDays: 3, moq: 0, lastVersionNo: 1, updatedByName: null, updatedAt: null,
};

const preview: SinglePreview = {
  previewId: '11111111-2222-3333-4444-555555555555',
  kind: 'SINGLE',
  baseVersion: 40,
  createdAt: '2026-12-21T10:00:00+08:00',
  item: {
    storeCode: 'S001', storeName: '上海徐汇店', productCode: 'P004', productName: '鸡蛋 30枚', rowNo: null,
    before: { safetyDays: 5, cycleDays: 3, moq: 0 }, after: { safetyDays: 7, cycleDays: 3, moq: 0 },
    inBatch: true, batchParams: { safetyDays: 5, cycleDays: 3, moq: 0 }, currentStock: 20,
    suggestedStockBefore: 30, suggestedStockAfter: 37, qtyBefore: 10, qtyAfter: 17, qtyDiff: 7, qtyChanged: true,
    suggestionStatus: 'CONFIRMED',
  },
  compareBatch: { batchNo: '20261221-01', paramVersionNo: 39, calcDate: '2026-12-21' },
  impact: { changedCount: 1, newlyIncludedCount: 0 },
  timing: { currentVersion: 40, nextVersion: 41, activeBatch: null, schedule: { available: true, nextTriggerAt: '2026-12-22T02:00:00+08:00', description: '每天 02:00 自动计算' } },
};

type FetchMock = { mock: { calls: [string, RequestInit][] } };

function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } });
}

function renderDialog(overrides: Partial<Parameters<typeof ParamEditDialog>[0]> = {}) {
  const props = { item, onClose: vi.fn(), onSaved: vi.fn(), onNoChange: vi.fn(), onCancelled: vi.fn(), ...overrides };
  render(
    <MemoryRouter>
      <ParamEditDialog {...props} />
    </MemoryRouter>,
  );
  return props;
}

beforeEach(() => {
  document.cookie = 'XSRF-TOKEN=t';
});
afterEach(() => vi.restoreAllMocks());

it('校验失败时在出错字段下显示原因并标红，输入保留，不出预览', async () => {
  vi.spyOn(globalThis, 'fetch').mockResolvedValue(
    json(
      {
        code: 'VALIDATION_FAILED',
        message: '保存不成功，请修改标红的字段。参数保持原值。',
        fieldErrors: [{ field: 'safetyDays', code: 'OUT_OF_RANGE', message: '安全库存天数需在 0～60 之间（允许 0～60 的整数）' }],
      },
      400,
    ),
  );
  renderDialog();
  const input = screen.getByRole('textbox', { name: '安全库存天数' });
  await userEvent.clear(input);
  await userEvent.type(input, '75');
  await userEvent.click(screen.getByRole('button', { name: '下一步：查看影响' }));
  await waitFor(() => expect(screen.getByRole('alert')).toHaveTextContent('保存不成功'));
  expect(input).toHaveAttribute('aria-invalid', 'true');
  expect(input).toHaveValue('75');
  expect(screen.getByText('安全库存天数需在 0～60 之间（允许 0～60 的整数）')).toBeInTheDocument();
  const call = (globalThis.fetch as unknown as FetchMock).mock.calls[0];
  expect(call[0]).toBe('/api/params/S001/P004/impact-preview');
  expect(JSON.parse(call[1].body as string)).toEqual({ safetyDays: 75, cycleDays: 3, moq: 0 });
  expect(screen.queryByRole('dialog', { name: '保存前确认：这次修改的影响' })).not.toBeInTheDocument();
});

it('新建时标题为“设置参数（新建）”并说明目前不参与计算；提交前写明还没有保存', () => {
  renderDialog({ item: { ...item, missing: true, safetyDays: null, cycleDays: null, moq: null } });
  expect(screen.getByRole('dialog', { name: '设置参数（新建）' })).toBeInTheDocument();
  expect(screen.getByText(/目前不参与计算/)).toBeInTheDocument();
  expect(screen.getByText('提交后先显示这次修改的影响，此时还没有保存。')).toBeInTheDocument();
});

it('提交后先出影响预览；“返回修改”保留输入；确认后回调保存结果', async () => {
  const confirmResult = { previewId: preview.previewId, kind: 'SINGLE', versionBefore: 40, versionAfter: 41, revisionCount: 1, item, importRecord: null, timing: preview.timing, duplicate: false };
  const fetchMock = vi.spyOn(globalThis, 'fetch').mockImplementation(async (url) => {
    const u = String(url);
    if (u.endsWith('/impact-preview')) return json({ changed: true, currentVersion: 40, item, preview });
    if (u.endsWith('/cancellation')) return json({ previewId: preview.previewId, status: 'CANCELLED', currentVersion: 40 });
    return json(confirmResult);
  });
  const props = renderDialog();
  const input = screen.getByRole('textbox', { name: '安全库存天数' });
  await userEvent.clear(input);
  await userEvent.type(input, '7');
  await userEvent.click(screen.getByRole('button', { name: '下一步：查看影响' }));
  const dlg = await screen.findByRole('dialog', { name: '保存前确认：这次修改的影响' });
  expect(dlg).toHaveTextContent('参数还没有保存');
  expect(dlg).toHaveTextContent('20261221-01');
  expect(dlg).toHaveTextContent('参数已变，建议复核');
  expect(screen.getByRole('table', { name: '影响明细' })).toHaveTextContent('+7');
  expect(screen.getByRole('region', { name: '与计算的先后' })).toHaveTextContent('确认后生成参数版本 v41（当前 v40）');

  await userEvent.click(screen.getByRole('button', { name: '返回修改' }));
  expect(screen.getByRole('textbox', { name: '安全库存天数' })).toHaveValue('7');

  await userEvent.click(screen.getByRole('button', { name: '下一步：查看影响' }));
  await userEvent.click(await screen.findByRole('button', { name: '确认保存' }));
  await waitFor(() => expect(props.onSaved).toHaveBeenCalled());
  expect(fetchMock.mock.calls.some(([u]) => String(u).endsWith('/confirmation'))).toBe(true);
});

it('确认时参数已被他人修改：回到编辑框、保留输入、按钮为“重新查看影响”', async () => {
  vi.spyOn(globalThis, 'fetch').mockImplementation(async (url) => {
    const u = String(url);
    if (u.endsWith('/impact-preview')) return json({ changed: true, currentVersion: 40, item, preview });
    return json({ code: 'PARAM_VERSION_CHANGED', message: '参数已被他人修改，请重新查看影响后再保存', previewVersion: 40, currentVersion: 41 }, 409);
  });
  renderDialog();
  const input = screen.getByRole('textbox', { name: '安全库存天数' });
  await userEvent.clear(input);
  await userEvent.type(input, '7');
  await userEvent.click(screen.getByRole('button', { name: '下一步：查看影响' }));
  await userEvent.click(await screen.findByRole('button', { name: '确认保存' }));
  const alert = await screen.findByRole('alert');
  expect(alert).toHaveTextContent('参数已被他人修改，请重新查看影响后再保存。');
  expect(alert).toHaveTextContent('打开预览时参数版本为 v40，现在为 v41');
  expect(screen.getByRole('textbox', { name: '安全库存天数' })).toHaveValue('7');
  expect(screen.getByRole('button', { name: '重新查看影响' })).toBeInTheDocument();
});

it('估算失败时只有“取消”“重试”，不能保存', async () => {
  vi.spyOn(globalThis, 'fetch').mockResolvedValue(
    json({ code: 'IMPACT_ESTIMATE_FAILED', message: '暂时无法估算这次修改的影响，参数没有保存' }, 503),
  );
  renderDialog();
  await userEvent.clear(screen.getByRole('textbox', { name: '安全库存天数' }));
  await userEvent.type(screen.getByRole('textbox', { name: '安全库存天数' }), '7');
  await userEvent.click(screen.getByRole('button', { name: '下一步：查看影响' }));
  await screen.findByText('暂时无法估算这次修改的影响，参数没有保存。');
  expect(screen.getByRole('button', { name: '重试' })).toBeInTheDocument();
  expect(screen.getByRole('button', { name: '取消' })).toBeInTheDocument();
  expect(screen.queryByRole('button', { name: '确认保存' })).not.toBeInTheDocument();
});

it('三项都与现值相同：不出预览，回调“没有改动”', async () => {
  vi.spyOn(globalThis, 'fetch').mockResolvedValue(json({ changed: false, currentVersion: 40, item, preview: null }));
  const props = renderDialog();
  await userEvent.click(screen.getByRole('button', { name: '下一步：查看影响' }));
  await waitFor(() => expect(props.onNoChange).toHaveBeenCalled());
});
