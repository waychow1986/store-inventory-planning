import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { ParamEditDialog } from '../components/ParamEditDialog';
import type { ParamItem } from '../api/types';

const item: ParamItem = {
  storeCode: 'S001', storeName: '上海徐汇店', productCode: 'P004', productName: '鸡蛋 30枚', missing: false,
  safetyDays: 5, cycleDays: 3, moq: 0, lastVersionNo: 1, updatedByName: null, updatedAt: null,
};

afterEach(() => vi.restoreAllMocks());

it('保存失败时在出错字段下显示原因并标红，输入保留', async () => {
  document.cookie = 'XSRF-TOKEN=t';
  vi.spyOn(globalThis, 'fetch').mockResolvedValue(
    new Response(
      JSON.stringify({
        code: 'VALIDATION_FAILED',
        message: '保存不成功，请修改标红的字段。参数保持原值。',
        fieldErrors: [{ field: 'safetyDays', code: 'OUT_OF_RANGE', message: '安全库存天数需在 0～60 之间（允许 0～60 的整数）' }],
      }),
      { status: 400 },
    ),
  );
  render(<ParamEditDialog item={item} onClose={() => {}} onSaved={() => {}} />);
  const input = screen.getByRole('textbox', { name: '安全库存天数' });
  await userEvent.clear(input);
  await userEvent.type(input, '75');
  await userEvent.click(screen.getByRole('button', { name: '保存' }));
  await waitFor(() => expect(screen.getByRole('alert')).toHaveTextContent('保存不成功'));
  expect(input).toHaveAttribute('aria-invalid', 'true');
  expect(input).toHaveValue('75');
  expect(screen.getByText('安全库存天数需在 0～60 之间（允许 0～60 的整数）')).toBeInTheDocument();
  const body = JSON.parse(((globalThis.fetch as unknown as { mock: { calls: [string, RequestInit][] } }).mock.calls[0][1].body) as string);
  expect(body).toEqual({ safetyDays: 75, cycleDays: 3, moq: 0 });
});

it('新建时标题为“设置参数（新建）”并说明目前不参与计算', () => {
  render(<ParamEditDialog item={{ ...item, missing: true, safetyDays: null, cycleDays: null, moq: null }} onClose={() => {}} onSaved={() => {}} />);
  expect(screen.getByRole('dialog', { name: '设置参数（新建）' })).toBeInTheDocument();
  expect(screen.getByText(/目前不参与计算/)).toBeInTheDocument();
});
