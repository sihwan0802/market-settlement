import { useState } from 'react';
import * as PortOne from '@portone/browser-sdk/v2';
import { api, dateTime, DELIVERY_STATUS, ORDER_STATUS, Pager, PRODUCT_STATUS, Table, usePage, won } from './common.jsx';

// 상점 아이디와 채널 키는 브라우저에 노출되는 공개 값이다 (API 시크릿은 서버에만 있다)
const STORE_ID = import.meta.env.VITE_PORTONE_STORE_ID;
const CHANNEL_KEY = import.meta.env.VITE_PORTONE_CHANNEL_KEY;

export function Products({ role, run, fail, notify, addToCart }) {
  const [q, setQ] = useState('');
  const list = usePage(q ? `/api/products?q=${encodeURIComponent(q)}` : '/api/products', { fail });
  const [selected, setSelected] = useState(null);
  const [quantity, setQuantity] = useState(1);

  const open = (id) => run(async () => {
    setQuantity(1);
    setSelected(await api(`/api/products/${id}`));
  });

  const search = (e) => {
    e.preventDefault();
    list.setPage(0);
    setQ(new FormData(e.target).get('q').trim());
  };

  if (selected) {
    const add = (e) => {
      e.preventDefault();
      addToCart(selected, Number(quantity));
      notify(`${selected.name} ${quantity}개를 장바구니에 담았습니다.`);
    };
    return (
      <section>
        <button className="link" onClick={() => setSelected(null)}>목록으로</button>
        <h2>{selected.name}</h2>
        {selected.imageUrl && <img className="photo" src={selected.imageUrl} alt={selected.name} />}
        {selected.description && <p className="description">{selected.description}</p>}
        <dl>
          <dt>가격</dt><dd>{won(selected.price)}</dd>
          <dt>재고</dt><dd>{selected.stock}개</dd>
          <dt>상태</dt><dd>{PRODUCT_STATUS[selected.status] ?? selected.status}</dd>
        </dl>
        {role === 'BUYER' && selected.status === 'ON_SALE' && (
          <form className="inline" onSubmit={add}>
            <label>수량<input type="number" min={1} value={quantity} onChange={(e) => setQuantity(e.target.value)} required /></label>
            <button className="primary">장바구니 담기</button>
          </form>
        )}
        {!role && <p><a href="#login">로그인</a> 후 구매할 수 있습니다.</p>}
      </section>
    );
  }

  return (
    <section>
      <h2>상품</h2>
      <form className="inline search" onSubmit={search}>
        <input name="q" type="search" maxLength={100} defaultValue={q} placeholder="상품명 검색" aria-label="상품명 검색" />
        <button>검색</button>
      </form>
      <Table head={['상품명', '가격', '상태']} rows={list.rows} empty={q ? '검색 결과가 없습니다.' : '등록된 상품이 없습니다.'}>
        {(p) => (
          <tr key={p.id}>
            <td>
              {p.imageUrl && <img className="thumb" src={p.imageUrl} alt="" />}
              <button className="link" onClick={() => open(p.id)}>{p.name}</button>
            </td>
            <td className="num">{won(p.price)}</td>
            <td>{PRODUCT_STATUS[p.status] ?? p.status}</td>
          </tr>
        )}
      </Table>
      <Pager {...list} />
    </section>
  );
}

export function Cart({ token, run, notify, cart, setCart }) {
  const [busy, setBusy] = useState(false);
  const total = cart.reduce((sum, i) => sum + i.price * i.quantity, 0);

  const change = (id, quantity) =>
    setCart(cart.map((i) => (i.id === id ? { ...i, quantity: Math.max(1, Math.floor(quantity) || 1) } : i)));

  const order = (e) => {
    e.preventDefault();
    const shipping = Object.fromEntries(new FormData(e.target));
    run(async () => {
    setBusy(true);
    try {
      const res = await api('/api/orders', {
        method: 'POST', token, body: { items: cart.map((i) => ({ productId: i.id, quantity: i.quantity })), shipping },
      });
      setCart([]);
      location.hash = 'orders';
      notify(`주문 ${res.id}번이 접수되었습니다. 결제를 진행해 주세요.`);
    } finally {
      setBusy(false);
    }
    });
  };

  return (
    <section>
      <h2>장바구니</h2>
      <Table head={['상품명', '가격', '수량', '금액', '']} rows={cart} empty="장바구니가 비어 있습니다.">
        {(i) => (
          <tr key={i.id}>
            <td>{i.name}</td>
            <td className="num">{won(i.price)}</td>
            <td><input type="number" min={1} value={i.quantity} aria-label={`${i.name} 수량`} onChange={(e) => change(i.id, Number(e.target.value))} /></td>
            <td className="num">{won(i.price * i.quantity)}</td>
            <td><button onClick={() => setCart(cart.filter((c) => c.id !== i.id))}>삭제</button></td>
          </tr>
        )}
      </Table>
      {cart.length > 0 && (
        <form onSubmit={order}>
          <div className="total"><span>합계 <strong>{won(total)}</strong></span></div>
          <h2>배송지</h2>
          <div className="stack">
            <label>받는 사람<input name="recipient" maxLength={50} required /></label>
            <label>연락처<input name="phone" type="tel" pattern="[0-9\-]{9,20}" placeholder="010-0000-0000" required /></label>
            <label>주소<input name="address" maxLength={300} required /></label>
          </div>
          <p className="note">연습용 서비스입니다. 실제 이름, 연락처, 주소는 넣지 마세요.</p>
          <button className="primary" disabled={busy}>주문하기</button>
        </form>
      )}
    </section>
  );
}

export function Orders({ token, run, fail, notify }) {
  const list = usePage('/api/orders', { token, fail });
  const [busy, setBusy] = useState(false);
  const [refunding, setRefunding] = useState(null); // 환불 확인 중인 주문 항목 id
  const [canceling, setCanceling] = useState(null); // 취소 확인 중인 주문 id

  const act = (task) => run(async () => {
    setBusy(true);
    try {
      await task();
    } finally {
      setBusy(false);
      list.reload();
    }
  });

  const pay = (o) => act(async () => {
    const response = await PortOne.requestPayment({
      storeId: STORE_ID,
      channelKey: CHANNEL_KEY,
      paymentId: `order-${o.id}-${Date.now()}`, // 서버가 이 형식으로 주문을 찾는다
      orderName: o.items[0]?.productName ?? `주문 ${o.id}`,
      totalAmount: o.totalAmount,
      currency: 'KRW',
      payMethod: 'CARD',
      redirectUrl: window.location.origin, // 모바일은 화면이 넘어갔다 돌아온다. 그때는 웹훅이 반영한다
    });
    if (response?.code) throw new Error(response.message || '결제가 취소되었습니다');
    if (!response) return;
    // 금액과 상태는 서버가 PortOne에 다시 조회해서 확인한다
    await api(`/api/orders/${o.id}/payments`, { method: 'POST', token, body: { paymentId: response.paymentId } });
    notify(`주문 ${o.id}번 결제가 완료되었습니다.`);
  });

  const refund = (orderId, itemId) => act(async () => {
    setRefunding(null);
    await api(`/api/orders/${orderId}/refunds`, { method: 'POST', token, body: { orderItemId: itemId } });
    notify('환불이 처리되었습니다.');
  });

  const cancel = (orderId) => act(async () => {
    setCanceling(null);
    await api(`/api/orders/${orderId}/cancel`, { method: 'POST', token });
    notify('주문을 취소했습니다.');
  });

  const receive = (orderId, itemId) => act(async () => {
    await api(`/api/orders/${orderId}/items/${itemId}/receive`, { method: 'POST', token });
    notify('수령확인했습니다.');
  });

  const paid = (o) => o.status === 'PAID' || o.status === 'PARTIAL_REFUNDED';
  const canRefund = (o, i) => paid(o) && !i.refunded && i.deliveryStatus === 'READY';

  return (
    <section>
      <h2>주문내역</h2>
      {list.rows?.length === 0 && <p className="empty">주문이 없습니다.</p>}
      {list.rows?.map((o) => (
        <div className="order" key={o.id}>
          <div className="order-head">
            <span>주문번호 {o.id} · {dateTime(o.orderedAt)}</span>
            <strong>{ORDER_STATUS[o.status] ?? o.status}</strong>
          </div>
          <table>
            <tbody>
              {o.items.map((i) => (
                <tr key={i.id}>
                  <td>{i.productName}</td>
                  <td className="num">{i.quantity}개</td>
                  <td className="num">{won(i.amount)}</td>
                  <td>
                    {paid(o) && !i.refunded && DELIVERY_STATUS[i.deliveryStatus]}
                    {i.trackingNo && ` (송장 ${i.trackingNo})`}
                  </td>
                  <td className="actions">
                    {i.refunded && '환불'}
                    {i.deliveryStatus === 'SHIPPED' && <button disabled={busy} onClick={() => receive(o.id, i.id)}>수령확인</button>}
                    {canRefund(o, i) && refunding !== i.id && <button onClick={() => setRefunding(i.id)}>환불</button>}
                    {canRefund(o, i) && refunding === i.id && (
                      <>
                        환불할까요?
                        <button disabled={busy} onClick={() => refund(o.id, i.id)}>확인</button>
                        <button onClick={() => setRefunding(null)}>취소</button>
                      </>
                    )}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
          {o.recipient && <p className="note">배송지: {o.recipient}, {o.phone}, {o.address}</p>}
          <div className="total">
            {o.status === 'CREATED' && canceling !== o.id && <button onClick={() => setCanceling(o.id)}>주문취소</button>}
            {o.status === 'CREATED' && canceling === o.id && (
              <span className="actions">
                취소할까요?
                <button disabled={busy} onClick={() => cancel(o.id)}>확인</button>
                <button onClick={() => setCanceling(null)}>아니오</button>
              </span>
            )}
            <span>결제금액 <strong>{won(o.totalAmount)}</strong></span>
            {o.status === 'CREATED' && STORE_ID && CHANNEL_KEY && (
              <button className="primary" disabled={busy} onClick={() => pay(o)}>결제하기</button>
            )}
          </div>
        </div>
      ))}
      <Pager {...list} />
      {list.rows?.some((o) => o.status === 'CREATED') && (
        <p className="note">결제하지 않은 주문은 30분 뒤 자동 취소됩니다. 결제는 테스트 모드입니다.</p>
      )}
    </section>
  );
}
