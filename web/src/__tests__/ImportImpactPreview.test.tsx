import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router';
import { ImportImpactPreview } from '../components/ImportImpactPreview';
import type { ImpactItem, ImportPreview } from '../api/types';

const timing = { currentVersion: 40, nextVersion: 41, activeBatch: null, schedule: { available: false, nextTriggerAt: null, description: '' } };

const preview: ImportPreview = {
  previewId: '11111111-2222-3333-4444-555555555555', kind: 'IMPORT', baseVersion: 40, createdAt: '2026-12-21T10:00:00+08:00',
  importId: 7, fileName: '参数调整.csv', dataRowCount: 3, updatedCount: 1, createdCount: 1, unchangedCount: 1, revisionCount: 2,
  compareBatch: { batchNo: '20261221-01', paramVersionNo: 39, calcDate: '2026-12-21' },
  impact: { changedCount: 2, newlyIncludedCount: 1, unchangedQtyCount: 0, qtyBeforeTotal: 10, qtyAfterTotal: 25, qtyDiffTotal: 15, confirmedCount: 1 },
  stores: [{ code: 'S001', name: '上海徐汇店', count: 1 }, { code: 'S002', name: '上海浦东店', count: 1 }],
  products: [{ code: 'P001', name: '牛奶', count: 2 }],
  timing,
};

const row = (store: string, inBatch: boolean): ImpactItem => ({
  storeCode: store, storeName: '门店', productCode: 'P001', productName: '牛奶', rowNo: 2,
  before: inBatch ? { safetyDays: 1, cycleDays: 2, moq: 3 } : null, after: { safetyDays: 4, cycleDays: 2, moq: 3 },
  inBatch, batchParams: null, currentStock: 5, suggestedStockBefore: inBatch ? 10 : null, suggestedStockAfter: 20,
  qtyBefore: inBatch ? 10 : null, qtyAfter: 15, qtyDiff: inBatch ? 5 : null, qtyChanged: true, suggestionStatus: inBatch ? 'CONFIRMED' : null,
});

afterEach(() => vi.restoreAllMocks());

function renderPreview(p: ImportPreview = preview) {
  render(
    <MemoryRouter>
      <ImportImpactPreview preview={p} importedAt={p.createdAt} importedByName="甲" busy={false} error={null} onConfirm={() => {}} onCancel={() => {}} />
    </MemoryRouter>,
  );
}

it('显示统计、涉及的门店与商品，明细按筛选条件请求', async () => {
  const fetchMock = vi.spyOn(globalThis, 'fetch').mockImplementation(async () =>
    new Response(JSON.stringify({ items: [row('S001', true), row('S002', false)], total: 2, page: 1, size: 50 }), { status: 200 }),
  );
  renderPreview();
  const region = screen.getByRole('region', { name: '导入影响预览' });
  expect(region).toHaveTextContent('校验全部通过，参数还没有生效。');
  expect(region).toHaveTextContent('其中新增参与计算 1 条');
  expect(region).toHaveTextContent('10 → 25');
  expect(screen.getByRole('list', { name: '涉及的门店' })).toHaveTextContent('S001 上海徐汇店 · 1');
  expect(screen.getByRole('list', { name: '涉及的商品' })).toHaveTextContent('P001 牛奶 · 2');
  const table = await screen.findByRole('table', { name: '导入影响明细' });
  await waitFor(() => expect(table).toHaveTextContent('该批未参与计算'));
  expect(table).toHaveTextContent('新建');
  expect(String(fetchMock.mock.calls[0][0])).toBe(`/api/param-previews/${preview.previewId}/items?page=1&size=50`);

  await userEvent.selectOptions(screen.getByRole('combobox', { name: '按门店筛选' }), 'S002');
  await userEvent.click(screen.getByRole('checkbox', { name: '只看建议数量会变化的' }));
  await waitFor(() =>
    expect(String(fetchMock.mock.calls.at(-1)![0])).toBe(`/api/param-previews/${preview.previewId}/items?storeCode=S002&changedOnly=true&page=1&size=50`),
  );
  expect(screen.getByRole('button', { name: '确认导入' })).toBeEnabled();
  expect(screen.getByRole('button', { name: '取消导入' })).toBeEnabled();
});

it('没有对比批次：写明无法估算，没有估算列与“只看会变化的”', async () => {
  vi.spyOn(globalThis, 'fetch').mockImplementation(async () =>
    new Response(JSON.stringify({ items: [], total: 0, page: 1, size: 50 }), { status: 200 }),
  );
  renderPreview({ ...preview, compareBatch: null, impact: null });
  expect(screen.getByText('还没有已完成的计算批次，无法估算建议变化。你仍可以确认导入。')).toBeInTheDocument();
  expect(screen.queryByRole('checkbox', { name: '只看建议数量会变化的' })).not.toBeInTheDocument();
  expect(screen.getByRole('table', { name: '导入影响明细' })).not.toHaveTextContent('改后');
  await screen.findByText('没有符合条件的门店商品');
});
