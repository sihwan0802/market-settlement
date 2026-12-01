import { useState } from 'react';
import { api, dateTime, DELIVERY_STATUS, ORDER_STATUS, Pager, SETTLEMENT_STATUS, Table, usePage, won } from './common.jsx';

const REFUND_STATUS = { REQUESTED: '처리중', COMPLETED: '완료', FAILED: '실패' };

export function AdminSettlements({ token, run, fail, notify }) {
  const list = usePage('/api/admin/settlements', { token, fail });
  const [result, setResult] = useState(null);
  const [detail, setDetail] = useState(null); // { id, rows }
  const yesterday = new Date(Date.now() - 86_400_000).toLocaleDateString('sv-SE');

  const daily = (e) => {
    e.preventDefault();
    const date = new FormData(e.target).get('date');
    run(async () => {
      setResult(await api(`/api/admin/settlements/daily?date=${date}`, { method: 'POST', token }));
      list.reload();
    });
  };

  const show = (id) => run(async () => setDetail({ id, rows: await api(`/api/admin/settlements/${id}/items`, { token }) }));

  const approve = (id) => run(async () => {
    await api(`/api/admin/settlements/${id}/approve`, { method: 'POST', token });
    list.reload();
    notify('정산을 확정했습니다.');
  });

  return (
    <>
      <section>
        <h2>정산 실행</h2>
        <form className="inline" onSubmit={daily}>
          <label>정산 날짜<input name="date" type="date" defaultValue={yesterday} required /></label>
          <button className="primary">실행</button>
        </form>
        {result && (
          <dl>
            <dt>날짜</dt><dd>{result.date}</dd>
            <dt>새로 만든 정산</dt><dd>{result.created}건{result.skipped && ' (이미 실행 중이라 건너뜀)'}</dd>
            <dt>정합성 오류</dt><dd>{result.inconsistentIds.length ? result.inconsistentIds.join(', ') : '없음'}</dd>
            <dt>누락 (최근 7일)</dt>
            <dd>{result.missing.length ? result.missing.map((m) => `${m.date} 판매자 ${m.sellerId}`).join(', ') : '없음'}</dd>
          </dl>
        )}
      </section>
      <section>
        <h2>정산 목록</h2>
        <Table head={['날짜', '가게', '매출', '환불', '배송비', '수수료', '정산액', '상태', '']} rows={list.rows} empty="정산이 없습니다.">
          {(s) => (
            <tr key={s.id}>
              <td>{s.settleDate}</td>
              <td>{s.storeName}</td>
              <td className="num">{won(s.grossSales)}</td>
              <td className="num">{won(s.refundAmount)}</td>
              <td className="num">{won(s.shippingAmount)}</td>
              <td className="num">{won(s.feeAmount)}</td>
              <td className="num">{won(s.netAmount)}</td>
              <td>{SETTLEMENT_STATUS[s.status] ?? s.status}</td>
              <td className="actions">
                <button onClick={() => show(s.id)}>내역</button>
                {s.status === 'PENDING' && <button onClick={() => approve(s.id)}>확정</button>}
              </td>
            </tr>
          )}
        </Table>
        <Pager {...list} />
      </section>
      {detail && (
        <section>
          <h2>정산 {detail.id}번 내역</h2>
          <Table head={['구분', '주문번호', '상품명', '금액']} rows={detail.rows.map((r, i) => ({ ...r, key: i }))} empty="내역이 없습니다.">
            {(r) => (
              <tr key={r.key}>
                <td>{{ SALE: '판매', SHIPPING: '배송비', REFUND: '환불' }[r.sourceType]}</td>
                <td><a href={`#admin-orders/${r.orderId}`}><u>{r.orderId}</u></a></td>
                <td>{r.productName}</td>
                <td className="num">{r.sourceType === 'REFUND' && '-'}{won(r.amount)}</td>
              </tr>
            )}
          </Table>
        </section>
      )}
    </>
  );
}

export function AdminOrders({ token, fail, orderId }) {
  const list = usePage(orderId ? `/api/admin/orders?orderId=${orderId}` : '/api/admin/orders', { token, fail });

  const search = (e) => {
    e.preventDefault();
    const id = new FormData(e.target).get('id');
    location.hash = id ? `admin-orders/${id}` : 'admin-orders';
  };

  return (
    <section>
      <h2>전체 주문</h2>
      <form className="inline" onSubmit={search}>
        <input name="id" type="number" min={1} defaultValue={orderId} placeholder="주문번호" aria-label="주문번호" />
        <button>조회</button>
      </form>
      <Table head={['번호', '주문일시', '구매자', '상품', '금액', '상태']} rows={list.rows} empty="주문이 없습니다.">
        {(o) => (
          <tr key={o.id}>
            <td>{o.id}</td>
            <td>{dateTime(o.orderedAt)}</td>
            <td>{o.buyerEmail}</td>
            <td>
              {o.items.map((i) => (
                <div key={i.id}>
                  {i.productName} {i.quantity}개 · {i.refunded ? '환불' : o.status === 'CREATED' || o.status === 'CANCELED' ? '-' : DELIVERY_STATUS[i.deliveryStatus]}
                </div>
              ))}
            </td>
            <td className="num">{won(o.totalAmount)}</td>
            <td>{ORDER_STATUS[o.status] ?? o.status}</td>
          </tr>
        )}
      </Table>
      <Pager {...list} />
    </section>
  );
}

export function AdminRefunds({ token, fail }) {
  const list = usePage('/api/admin/refunds', { token, fail });
  return (
    <section>
      <h2>전체 환불</h2>
      <Table head={['요청일시', '주문번호', '상품명', '금액', '사유', '상태']} rows={list.rows} empty="환불이 없습니다.">
        {(r) => (
          <tr key={r.id}>
            <td>{dateTime(r.requestedAt)}</td>
            <td><a href={`#admin-orders/${r.orderId}`}><u>{r.orderId}</u></a></td>
            <td>{r.productName}</td>
            <td className="num">{won(r.amount)}</td>
            <td>{r.reason}</td>
            <td>{REFUND_STATUS[r.status] ?? r.status}</td>
          </tr>
        )}
      </Table>
      <Pager {...list} />
    </section>
  );
}
