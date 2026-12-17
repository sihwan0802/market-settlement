import { Fragment, useEffect, useRef, useState } from 'react';
import * as PortOne from '@portone/browser-sdk/v2';
import { Feedback } from './Feedback.jsx';
import { api, CATEGORY, couponText, dateTime, DELIVERY_STATUS, ORDER_STATUS, Pager, PRODUCT_STATUS, RETURN_REASON, RETURN_STATUS, RETURN_TYPE, shippingText, Table, usePage, won } from './common.jsx';

// 상점 아이디와 채널 키는 브라우저에 노출되는 공개 값이다 (API 시크릿은 서버에만 있다)
const STORE_ID = import.meta.env.VITE_PORTONE_STORE_ID;
const CHANNEL_KEY = import.meta.env.VITE_PORTONE_CHANNEL_KEY;
const CAN_PAY = Boolean(STORE_ID && CHANNEL_KEY);

// 모바일처럼 결제 화면으로 넘어갔다 돌아오는 경우를 위해, 어떤 주문을 결제 중인지 남긴다
const PENDING = 'pendingPayment';

/** 결제창을 연다. 닫거나 실패하면 예외. 화면이 넘어가는 경우에는 값이 없고 finishRedirect가 이어서 처리한다. */
async function openPayment(orderId, orderName, totalAmount, cancelOnFail = false) {
  sessionStorage.setItem(PENDING, JSON.stringify({ orderId, cancelOnFail }));
  const response = await PortOne.requestPayment({
    storeId: STORE_ID,
    channelKey: CHANNEL_KEY,
    paymentId: `order-${orderId}-${Date.now()}`, // 서버가 이 형식으로 주문을 찾는다
    orderName,
    totalAmount,
    currency: 'KRW',
    payMethod: 'CARD',
    redirectUrl: window.location.origin,
  });
  if (response?.code) throw new Error(response.message || '결제가 취소되었습니다');
  return response;
}

// 금액과 상태는 서버가 PortOne에 다시 조회해서 확인한다
const confirmPayment = (token, orderId, paymentId) =>
  api(`/api/orders/${orderId}/payments`, { method: 'POST', token, body: { paymentId } });

/** 결제 화면에서 돌아온 주소(?paymentId=..&code=..)를 처리한다. 실패면 code가 붙는다. */
export async function finishRedirect({ search, token, notify, setCart }) {
  const query = new URLSearchParams(search);
  const paymentId = query.get('paymentId');
  const orderId = Number(paymentId.split('-')[1]);
  const pending = JSON.parse(sessionStorage.getItem(PENDING) ?? 'null');
  sessionStorage.removeItem(PENDING);

  if (query.get('code')) {
    // 이 탭에서 장바구니 결제를 시작한 주문만 취소한다 (남이 만든 링크로 주문이 취소되지 않게)
    const fromCart = pending?.orderId === orderId && pending.cancelOnFail;
    if (fromCart) await api(`/api/orders/${orderId}/cancel`, { method: 'POST', token }).catch(() => {});
    location.hash = fromCart ? 'cart' : 'orders';
    // 결제를 시작한 탭이 아니면 주소의 문구를 화면에 옮기지 않는다
    throw new Error((pending?.orderId === orderId && query.get('message')) || '결제가 취소되었습니다');
  }

  setCart([]);
  try {
    await confirmPayment(token, orderId, paymentId);
    notify(`주문 ${orderId}번 결제가 완료되었습니다.`);
  } finally {
    location.hash = 'orders'; // 확인이 끝난 뒤에 이동해야 목록에 결제 상태가 보인다
  }
}

/** 주문 취소(발송 전)나 반품·교환(발송 후)할 상품과 수량을 고르는 창. */
function ClaimDialog({ mode, order, items, token, busy, onSubmit, onClose }) {
  const returning = mode === 'return';
  const title = returning ? '반품·교환 신청' : '주문 취소';
  const [reason, setReason] = useState('CHANGE_OF_MIND');
  const [type, setType] = useState('RETURN');
  const exchange = returning && type === 'EXCHANGE'; // 교환은 남은 수량 전체
  const dialog = useRef(null);
  const [picked, setPicked] = useState(items.length === 1 ? { [items[0].id]: true } : {});
  const [quantities, setQuantities] = useState({}); // 안 고른 항목은 남은 수량 전체
  const [preview, setPreview] = useState(null);
  useEffect(() => { dialog.current.showModal(); }, []);

  const lines = items.filter((i) => picked[i.id])
    .map((i) => ({ orderItemId: i.id, quantity: (!exchange && quantities[i.id]) || i.quantity - i.refundedQuantity }));
  const chargeReturnFee = returning && reason === 'CHANGE_OF_MIND';
  const chosen = exchange || lines.length === 0 ? '' : JSON.stringify({ lines, chargeReturnFee });

  // 배송비와 할인 몫은 서버만 알아서, 고를 때마다 물어본다
  useEffect(() => {
    setPreview(null);
    if (!chosen) return undefined;
    let stale = false;
    api(`/api/orders/${order.id}/refunds/preview`, { method: 'POST', token, body: JSON.parse(chosen) })
      .then((p) => { if (!stale) setPreview(p); })
      .catch((e) => { if (!stale) setPreview({ error: e.message }); });
    return () => { stale = true; };
  }, [chosen, order.id, token]);

  const submit = (e) => {
    e.preventDefault();
    const form = new FormData(e.target);
    onSubmit(lines, returning ? { type, reason, detail: form.get('detail') } : { reason: form.get('reason') });
  };

  return (
    <dialog ref={dialog} className="refund-dialog" onClose={onClose} aria-labelledby="claim-title">
      <h2 id="claim-title">{title}</h2>
      <p className="note">주문번호 {order.id} · {dateTime(order.orderedAt)}</p>
      <form onSubmit={submit}>
        <ul>
          {items.map((i) => {
            const remaining = i.quantity - i.refundedQuantity;
            return (
              <li key={i.id}>
                <input type="checkbox" id={`refund-${i.id}`} checked={!!picked[i.id]} onChange={(e) => setPicked({ ...picked, [i.id]: e.target.checked })} />
                <Photo product={{ imageUrl: i.imageUrl, name: i.productName }} />
                <label htmlFor={`refund-${i.id}`}>
                  <span>{i.productName}</span>
                  <span className="note">{won(i.unitPrice)} × {i.quantity}개 = {won(i.amount)}</span>
                  {i.refundedQuantity > 0 && <span className="note">{i.refundedQuantity}개는 이미 환불</span>}
                </label>
                <select value={exchange ? remaining : quantities[i.id] ?? remaining} onChange={(e) => setQuantities({ ...quantities, [i.id]: Number(e.target.value) })} disabled={!picked[i.id] || exchange} aria-label={`${i.productName} 수량`}>
                  {Array.from({ length: remaining }, (_, n) => <option key={n + 1} value={n + 1}>{n + 1}개</option>)}
                </select>
              </li>
            );
          })}
        </ul>
        {returning && (
          <>
            <label>사유
              <select value={reason} onChange={(e) => { setReason(e.target.value); setType('RETURN'); }}>
                {Object.entries(RETURN_REASON).map(([value, label]) => <option key={value} value={value}>{label}</option>)}
              </select>
            </label>
            <label>처리 방법
              <select value={type} onChange={(e) => setType(e.target.value)}>
                <option value="RETURN">반품 (환불)</option>
                {reason !== 'CHANGE_OF_MIND' && <option value="EXCHANGE">교환 (같은 상품 재발송)</option>}
              </select>
            </label>
            <label>상세 내용<textarea name="detail" maxLength={500} rows={3} required /></label>
          </>
        )}
        {!exchange && (
          <div className="expected" aria-live="polite">
            <span>예상 환불 금액</span>
            <strong>{lines.length === 0 ? '상품을 골라 주세요' : preview === null ? '계산 중' : preview.error ?? won(preview.amount)}</strong>
            {preview?.shippingFee > 0 && <span className="note">배송비 {won(preview.shippingFee)} 포함</span>}
            {preview?.returnFee > 0 && <span className="note">반품 배송비 {won(preview.returnFee)} 차감</span>}
            {preview?.points > 0 && <span className="note">적립금 {won(preview.points)}은 다시 쌓입니다</span>}
          </div>
        )}
        {!returning && <label>사유 (선택) <input name="reason" maxLength={200} placeholder="예: 단순 변심" /></label>}
        <p className="note">
          {!returning ? '발송 전 상품은 취소하면 바로 환불됩니다. 쿠폰·적립금 할인분은 빼고 돌려드리고, 쓴 적립금은 다시 쌓입니다. 배송비는 같은 가게 상품을 모두 환불하면 함께 돌려드립니다.'
            : reason === 'CHANGE_OF_MIND' ? '단순변심 반품은 상품마다 가게 배송비를 환불 금액에서 뺍니다. 판매자가 상품을 받은 뒤 처리됩니다.'
              : '불량·오배송은 판매자가 배송비를 부담합니다. 판매자가 상품을 받은 뒤 처리됩니다.'}
        </p>
        <div className="buttons">
          <button type="button" onClick={onClose}>닫기</button>
          <button className="primary" disabled={busy || lines.length === 0}>{title}</button>
        </div>
      </form>
    </dialog>
  );
}

/** 이미지가 없으면 상품명 첫 글자를 대신 보여준다. */
function Photo({ product }) {
  return product.imageUrl
    ? <img className="photo" src={product.imageUrl} alt="" />
    : <span className="photo blank" aria-hidden="true">{product.name.slice(0, 1)}</span>;
}

function ProductGrid({ rows }) {
  return (
    <ul className="grid">
      {rows?.map((p) => (
        <li key={p.id}>
          <a className="card" href={`#product/${p.id}`}>
            <span className="thumb-box">
              <Photo product={p} />
              {p.status !== 'ON_SALE' && <span className="soldout">{PRODUCT_STATUS[p.status] ?? p.status}</span>}
            </span>
          </a>
          <a className="store" href={`#store/${p.sellerId}`}>{p.storeName}</a>
          <a className="card-text" href={`#product/${p.id}`}>
            <span>{p.name}</span>
            <strong>{won(p.price)}</strong>
            {p.reviewCount > 0 && <small className="rating">★ {p.rating.toFixed(1)} ({p.reviewCount})</small>}
          </a>
          <span className="card-no" aria-hidden="true">No.{String(p.id).padStart(4, '0')}</span>
        </li>
      ))}
    </ul>
  );
}

export function Wishes({ token, fail }) {
  const list = usePage('/api/me/wishes', { token, fail });
  return (
    <section>
      <h2>찜한 상품</h2>
      {list.rows?.length === 0 && <p className="empty">찜한 상품이 없습니다.</p>}
      <ProductGrid rows={list.rows} />
      <Pager {...list} />
    </section>
  );
}

export function Products({ q = '', seller, category, fail }) {
  const [filter, setFilter] = useState({ sort: 'LATEST', minPrice: '', maxPrice: '' });
  const params = new URLSearchParams(Object.entries({ q, seller, category, ...filter }).filter(([, v]) => v));
  const list = usePage(`/api/products?${params}`, { fail });
  const title = seller ? list.rows?.[0]?.storeName ?? '가게' : q ? `'${q}' 검색 결과` : CATEGORY[category] ?? '전체 상품';
  const filtered = q || category || filter.minPrice || filter.maxPrice;
  const empty = seller ? '이 가게에는 상품이 없습니다.' : filtered ? '조건에 맞는 상품이 없습니다.' : '등록된 상품이 없습니다.';
  const change = (next) => {
    setFilter({ ...filter, ...next });
    list.setPage(0);
  };
  const applyPrice = (e) => {
    e.preventDefault();
    change(Object.fromEntries(new FormData(e.target)));
  };

  return (
    <section>
      <div className="heading">
        {seller && <span>입점 가게</span>}
        <h1>{title}</h1>
      </div>
      {!seller && !q && (
        <nav className="categories" aria-label="카테고리">
          {[['', '전체'], ...Object.entries(CATEGORY)].map(([key, label]) => (
            <a key={key} href={key ? `#category/${key}` : '#'} aria-current={(category ?? '') === key ? 'page' : undefined}>{label}</a>
          ))}
        </nav>
      )}
      <div className="filters">
        <form className="inline" onSubmit={applyPrice}>
          <input name="minPrice" type="number" min={0} placeholder="최저가" aria-label="최저가" />
          <span>~</span>
          <input name="maxPrice" type="number" min={0} placeholder="최고가" aria-label="최고가" />
          <button>적용</button>
        </form>
        <select value={filter.sort} aria-label="정렬" onChange={(e) => change({ sort: e.target.value })}>
          <option value="LATEST">최신순</option>
          <option value="POPULAR">인기순</option>
          <option value="RATING">평점 높은순</option>
          <option value="REVIEWS">리뷰 많은순</option>
          <option value="PRICE_ASC">낮은 가격순</option>
          <option value="PRICE_DESC">높은 가격순</option>
        </select>
      </div>
      {list.rows?.length === 0 && <p className="empty">{empty}</p>}
      <ProductGrid rows={list.rows} />
      <Pager {...list} />
    </section>
  );
}

const REPORT_REASON = { FAKE: '허위·과장 광고', ILLEGAL: '불법·금지 상품', SPAM: '도배·스팸', ETC: '기타' };

function ReportForm({ id, token, run, notify }) {
  const [open, setOpen] = useState(false);
  const submit = (e) => {
    e.preventDefault();
    const body = Object.fromEntries(new FormData(e.target));
    run(async () => {
      await api(`/api/products/${id}/reports`, { method: 'POST', token, body });
      setOpen(false);
      notify('신고했습니다. 검토 결과는 알림으로 알려드립니다.');
    });
  };
  if (!open) return <button type="button" className="wish" onClick={() => setOpen(true)}>신고하기</button>;
  return (
    <form className="stack" onSubmit={submit}>
      <label>사유
        <select name="reason" required>
          {Object.entries(REPORT_REASON).map(([value, label]) => <option key={value} value={value}>{label}</option>)}
        </select>
      </label>
      <label>내용<textarea name="detail" maxLength={500} rows={3} required /></label>
      <button className="primary">신고하기</button>
    </form>
  );
}

export function ProductDetail({ id, token, role, run, fail, notify, addToCart }) {
  const [product, setProduct] = useState(null);
  const [quantity, setQuantity] = useState(1);
  const [wished, setWished] = useState(false);
  const [policy, setPolicy] = useState(null);
  const [options, setOptions] = useState(null);
  const [optionId, setOptionId] = useState('');

  useEffect(() => {
    api(`/api/products/${id}`).then(setProduct).catch(fail);
    api(`/api/products/${id}/options`).then(setOptions).catch(fail);
    api(`/api/products/${id}/shipping`).then(setPolicy).catch(() => {});
  }, [id]);

  useEffect(() => {
    if (role === 'BUYER') api(`/api/me/wishes/${id}`, { token }).then((r) => setWished(r.wished)).catch(fail);
  }, [id, role]);

  const toggleWish = () => run(async () => {
    await api(`/api/me/wishes/${id}`, { method: wished ? 'DELETE' : 'PUT', token });
    setWished(!wished);
  });

  if (!product || !options) return null;
  const option = options.find((o) => o.id === Number(optionId));
  const price = product.price + (option?.extraPrice ?? 0);
  const count = Math.max(1, Math.floor(quantity) || 1);

  const add = (e) => {
    if (!e.target.form.reportValidity()) return; // 옵션을 고르지 않았으면 담지 않는다
    addToCart(product, count, option);
    notify(`${product.name} ${count}개를 장바구니에 담았습니다.`);
  };
  const buyNow = (e) => {
    e.preventDefault();
    addToCart(product, count, option);
    location.hash = 'cart';
  };

  return (
    <section>
      <a href="#">목록으로</a>
      <div className="detail">
        <Photo product={product} />
        <div>
          <a className="store" href={`#store/${product.sellerId}`}>{product.storeName}</a>
          <h2>{product.name}</h2>
          <p className="price">{won(price)}</p>
          <dl>
            <dt>재고</dt><dd>{option?.stock ?? product.stock}개</dd>
            {policy && <><dt>배송비</dt><dd>{shippingText(policy)}</dd></>}
            <dt>상태</dt><dd>{PRODUCT_STATUS[product.status] ?? product.status}</dd>
          </dl>
          {role === 'BUYER' && product.status === 'ON_SALE' && (
            <form onSubmit={buyNow}>
              {options.length > 0 && (
                <div className="stack">
                  <label>
                    옵션
                    <select value={optionId} onChange={(e) => setOptionId(e.target.value)} required>
                      <option value="">선택해 주세요</option>
                      {options.map((o) => (
                        <option key={o.id} value={o.id} disabled={o.stock === 0}>
                          {o.name}{o.extraPrice > 0 && ` (+${won(o.extraPrice)})`}{o.stock === 0 && ' - 품절'}
                        </option>
                      ))}
                    </select>
                  </label>
                </div>
              )}
              <div className="stepper">
                <button type="button" aria-label="수량 줄이기" onClick={() => setQuantity(Math.max(1, count - 1))}>-</button>
                <input type="number" min={1} value={quantity} aria-label="수량" onChange={(e) => setQuantity(e.target.value)} required />
                <button type="button" aria-label="수량 늘리기" onClick={() => setQuantity(count + 1)}>+</button>
              </div>
              <p className="sum">총 상품금액 <strong>{won(price * count)}</strong></p>
              <div className="buy">
                <button type="button" className="big" onClick={add}>장바구니</button>
                <button className="primary big">바로 구매</button>
              </div>
            </form>
          )}
          {role === 'BUYER' && <button type="button" className="wish" aria-pressed={wished} onClick={toggleWish}>{wished ? '찜 해제' : '찜하기'}</button>}
          {role === 'BUYER' && <ReportForm id={id} token={token} run={run} notify={notify} />}
          {!role && <p><a href="#login">로그인</a> 후 구매할 수 있습니다.</p>}
        </div>
      </div>
      {product.description && (
        <>
          <h3 className="tab">상품 설명</h3>
          <p className="description">{product.description}</p>
        </>
      )}
      <Feedback productId={id} token={token} role={role} run={run} fail={fail} notify={notify} />
    </section>
  );
}

/** 저장한 배송지를 고르거나 직접 입력한다. initial이 없으면 가장 최근에 저장한 것을 채운다. */
function AddressFields({ token, initial }) {
  const [saved, setSaved] = useState([]);
  const [picked, setPicked] = useState(initial ?? null);
  useEffect(() => {
    // 못 불러와도 직접 입력하면 된다
    api('/api/me/addresses', { token }).then((rows) => {
      setSaved(rows);
      if (!initial) setPicked(rows[0] ?? null);
    }).catch(() => {});
  }, [token]);

  return (
    <>
      {saved.length > 0 && (
        <div className="stack">
          <label>
            저장한 배송지
            <select value={picked?.id ?? ''} onChange={(e) => setPicked(saved.find((a) => a.id === Number(e.target.value)) ?? null)}>
              {saved.map((a) => <option key={a.id} value={a.id}>{a.recipient}, {a.address}</option>)}
              <option value="">직접 입력</option>
            </select>
          </label>
        </div>
      )}
      {/* key가 바뀌면 입력칸이 고른 배송지 값으로 다시 만들어진다 */}
      <div className="stack" key={picked?.id ?? 'new'}>
        <label>받는 사람<input name="recipient" maxLength={50} defaultValue={picked?.recipient} required /></label>
        <label>연락처<input name="phone" type="tel" pattern="[0-9\-]{9,20}" placeholder="010-0000-0000" defaultValue={picked?.phone} required /></label>
        <label>주소<input name="address" maxLength={300} defaultValue={picked?.address} required /></label>
      </div>
    </>
  );
}

function ShippingDialog({ order, token, busy, onSubmit, onClose }) {
  const dialog = useRef(null);
  useEffect(() => { dialog.current.showModal(); }, []);
  const submit = (e) => {
    e.preventDefault();
    onSubmit(Object.fromEntries(new FormData(e.target)));
  };

  return (
    <dialog ref={dialog} className="refund-dialog" onClose={onClose} aria-labelledby="shipping-title">
      <h2 id="shipping-title">배송지 변경</h2>
      <p className="note">주문번호 {order.id} · 발송 전에만 바꿀 수 있습니다.</p>
      <form onSubmit={submit}>
        <AddressFields token={token} initial={{ recipient: order.recipient, phone: order.phone, address: order.address }} />
        <div className="buttons">
          <button type="button" onClick={onClose}>닫기</button>
          <button className="primary" disabled={busy}>변경</button>
        </div>
      </form>
    </dialog>
  );
}

export function Cart({ token, run, notify, cart, setCart }) {
  const [busy, setBusy] = useState(false);
  const [coupons, setCoupons] = useState([]);
  const [balance, setBalance] = useState(0);
  const [couponId, setCouponId] = useState('');
  const [points, setPoints] = useState('');
  useEffect(() => {
    api('/api/me/coupons', { token }).then(setCoupons).catch(() => {});
    api('/api/me/points', { token }).then((p) => setBalance(p.balance)).catch(() => {});
  }, [token]);

  const [quote, setQuote] = useState(null);
  const [quoteError, setQuoteError] = useState(null);
  const items = cart.map((i) => ({ productId: i.id, optionId: i.optionId, quantity: i.quantity }));
  const benefits = { memberCouponId: couponId ? Number(couponId) : null, usePoints: Number(points) || 0 };
  const quoteKey = JSON.stringify([items, benefits]);
  useEffect(() => {
    setQuote(null);
    setQuoteError(null);
    if (items.length === 0) return;
    let stale = false;
    // 팔지 않는 상품이 있거나 쿠폰 조건에 안 맞으면 계산에 실패한다
    api('/api/orders/quote', { method: 'POST', token, body: { items, ...benefits } })
      .then((q) => !stale && setQuote(q)).catch((e) => !stale && setQuoteError(e.message));
    return () => { stale = true; };
  }, [quoteKey, token]);
  const total = quote?.total ?? cart.reduce((sum, i) => sum + i.price * i.quantity, 0);
  const stores = Object.entries(Object.groupBy(cart, (i) => i.storeName ?? '가게'));

  const change = (item, quantity) =>
    setCart(cart.map((i) => (i === item ? { ...i, quantity: Math.max(1, Math.floor(quantity) || 1) } : i)));

  const order = (e) => {
    e.preventDefault();
    const { save, ...shipping } = Object.fromEntries(new FormData(e.target));
    run(async () => {
    setBusy(true);
    try {
      // 재고를 잡고 금액을 대조해야 해서 주문을 먼저 만들고 바로 결제창을 연다
      const res = await api('/api/orders', {
        method: 'POST', token, body: { items, shipping, ...benefits },
      });
      // 저장에 실패해도(10개 초과) 주문은 계속한다
      if (save) await api('/api/me/addresses', { method: 'POST', token, body: shipping }).catch(() => {});
      if (!CAN_PAY) {
        setCart([]);
        location.hash = 'orders';
        notify(`주문 ${res.id}번이 접수되었습니다.`);
        return;
      }
      const name = cart.length > 1 ? `${cart[0].name} 외 ${cart.length - 1}건` : cart[0].name;
      let response;
      try {
        response = await openPayment(res.id, name, res.totalAmount, true);
      } catch (error) {
        // 결제하지 않았으면 주문을 없던 일로 하고 장바구니는 남긴다. 취소가 실패해도 30분 뒤 자동 취소된다
        await api(`/api/orders/${res.id}/cancel`, { method: 'POST', token }).catch(() => {});
        throw error;
      }
      if (!response) return;
      // 여기부터는 돈이 나갔을 수 있으므로 확인이 실패해도 주문을 취소하지 않는다
      setCart([]);
      location.hash = 'orders';
      await confirmPayment(token, res.id, response.paymentId);
      notify(`주문 ${res.id}번 결제가 완료되었습니다.`);
    } finally {
      setBusy(false);
    }
    });
  };

  if (cart.length === 0) {
    return (
      <section>
        <h2>장바구니</h2>
        <p className="empty">장바구니가 비어 있습니다. <a href="#">상품 보러 가기</a></p>
      </section>
    );
  }

  return (
    <section>
      <h2>장바구니</h2>
      <form className="checkout" onSubmit={order}>
        <div>
          {stores.map(([store, items]) => (
            <div className="vendor" key={store}>
              <h3>{store}</h3>
              <Table head={['상품명', '가격', '수량', '금액', '']} rows={items}>
                {(i) => (
                  <tr key={`${i.id}-${i.optionId}`}>
                    <td>{i.name}</td>
                    <td className="num">{won(i.price)}</td>
                    <td><input type="number" min={1} value={i.quantity} aria-label={`${i.name} 수량`} onChange={(e) => change(i, Number(e.target.value))} /></td>
                    <td className="num">{won(i.price * i.quantity)}</td>
                    <td className="actions"><button type="button" onClick={() => setCart(cart.filter((c) => c !== i))}>삭제</button></td>
                  </tr>
                )}
              </Table>
            </div>
          ))}
          <h2 className="gap">배송지</h2>
          <AddressFields token={token} />
          <p><label className="check"><input name="save" type="checkbox" /> 이 배송지 저장</label></p>
          <h2 className="gap">할인</h2>
          <div className="stack">
            <label>
              쿠폰
              <select value={couponId} onChange={(e) => setCouponId(e.target.value)}>
                <option value="">사용 안 함</option>
                {coupons.map((c) => <option key={c.id} value={c.id}>{c.name} - {couponText(c)}</option>)}
              </select>
            </label>
            <label>
              적립금 (보유 {won(balance)})
              <input type="number" min={0} max={balance} value={points} onChange={(e) => setPoints(e.target.value)} placeholder="0" />
            </label>
            <p><button type="button" onClick={() => setPoints(String(balance))}>전액 사용</button></p>
            {quoteError && <p className="note">{quoteError}</p>}
          </div>
        </div>
        <aside className="summary">
          <h3>결제 금액</h3>
          <p><span>가게 {stores.length}곳, 상품 {cart.length}종</span><span>{cart.reduce((n, i) => n + i.quantity, 0)}개</span></p>
          {quote?.stores.map((q, n) => (
            <p key={n}><span>{q.storeName} 배송비</span><span>{q.shippingFee ? won(q.shippingFee) : '무료'}</span></p>
          ))}
          {quote?.couponDiscount > 0 && <p><span>쿠폰 할인</span><span>-{won(quote.couponDiscount)}</span></p>}
          {quote?.pointsUsed > 0 && <p><span>적립금 사용</span><span>-{won(quote.pointsUsed)}</span></p>}
          <p className="grand"><span>합계</span><strong>{won(total)}</strong></p>
          <button className="primary big" disabled={busy}>{CAN_PAY ? '결제하기' : '주문하기'}</button>
        </aside>
      </form>
    </section>
  );
}

const MAX_PHOTOS = 5;
const MAX_SIDE = 1600;

// 올리기 전에 브라우저에서 줄여 JPEG로 다시 그린다. 위치정보(EXIF)는 따라오지 않고, 사진 방향은 그릴 때 반영된다
async function shrink(file) {
  const image = await createImageBitmap(file, { imageOrientation: 'from-image' });
  const scale = Math.min(1, MAX_SIDE / Math.max(image.width, image.height));
  const canvas = document.createElement('canvas');
  canvas.width = Math.max(1, Math.round(image.width * scale));
  canvas.height = Math.max(1, Math.round(image.height * scale));
  const context = canvas.getContext('2d');
  context.fillStyle = '#fff'; // JPEG에는 투명이 없다
  context.fillRect(0, 0, canvas.width, canvas.height);
  context.drawImage(image, 0, 0, canvas.width, canvas.height);
  image.close();
  const blob = await new Promise((resolve) => canvas.toBlob(resolve, 'image/jpeg', 0.85));
  if (!blob) throw new Error('사진을 줄이지 못했습니다');
  return new File([blob], 'photo.jpg', { type: blob.type });
}

// 사진은 고를 때마다 더해지고, 올리기 전에 한 장씩 뺄 수 있다
function ReviewForm({ busy, onSubmit, fail }) {
  const [photos, setPhotos] = useState([]); // { file, url }
  const [shrinking, setShrinking] = useState(false);
  const latest = useRef(photos);
  latest.current = photos;
  useEffect(() => () => latest.current.forEach((p) => URL.revokeObjectURL(p.url)), []); // 폼이 닫힐 때

  const add = async (e) => {
    const files = [...e.target.files];
    e.target.value = '';
    if (photos.length + files.length > MAX_PHOTOS) return fail(new Error(`사진은 ${MAX_PHOTOS}장까지 올릴 수 있습니다`));
    setShrinking(true);
    try {
      const small = [];
      for (const file of files) small.push(await shrink(file)); // 한 장씩: 큰 사진을 한꺼번에 펼치면 메모리가 크게 든다
      if (small.some((f) => f.size > 2 * 1024 * 1024)) return fail(new Error('줄여도 2MB를 넘는 사진이 있습니다'));
      setPhotos((current) => [...current, ...small.map((file) => ({ file, url: URL.createObjectURL(file) }))]);
    } catch {
      fail(new Error('열 수 없는 사진이 있습니다. JPG·PNG·WEBP 파일을 골라 주세요'));
    } finally {
      setShrinking(false);
    }
  };
  const remove = (photo) => {
    URL.revokeObjectURL(photo.url);
    setPhotos((current) => current.filter((p) => p !== photo));
  };
  const submit = (e) => {
    e.preventDefault();
    const body = new FormData(e.target);
    photos.forEach((p) => body.append('photos', p.file));
    onSubmit(body);
  };

  return (
    <form className="stack post-form" onSubmit={submit}>
      <label>평점<select name="rating" defaultValue="5">{[5, 4, 3, 2, 1].map((n) => <option key={n} value={n}>{n}점</option>)}</select></label>
      <label>내용<textarea name="content" maxLength={1000} rows={3} required /></label>
      <label>사진 (선택, {photos.length}/{MAX_PHOTOS}장, 큰 사진은 자동으로 줄입니다)
        <input type="file" accept="image/jpeg,image/png,image/webp" multiple disabled={shrinking || photos.length >= MAX_PHOTOS} onChange={add} />
      </label>
      {photos.length > 0 && (
        <ul className="thumbs">
          {photos.map((p, n) => (
            <li key={p.url}>
              <img src={p.url} alt={`고른 사진 ${n + 1}`} />
              <button type="button" aria-label={`사진 ${n + 1} 빼기`} onClick={() => remove(p)}>×</button>
            </li>
          ))}
        </ul>
      )}
      <button className="primary" disabled={busy || shrinking}>{shrinking ? '사진 줄이는 중…' : '등록'}</button>
    </form>
  );
}

export function Orders({ token, run, fail, notify }) {
  const list = usePage('/api/orders', { token, fail, cursor: true });
  const [busy, setBusy] = useState(false);
  const [claim, setClaim] = useState(null); // 신청 창: { mode: 'refund' | 'return', order }
  const [canceling, setCanceling] = useState(null); // 취소 확인 중인 주문 id
  const [reviewing, setReviewing] = useState(null); // 리뷰를 쓰는 중인 주문 항목 id

  const act = (task) => run(async () => {
    setBusy(true);
    try {
      await task();
    } finally {
      setBusy(false);
      list.reload();
    }
  });

  // 결제를 끝내지 못하고 남은 주문(창을 그냥 닫은 경우 등)을 다시 결제한다
  const pay = (o) => act(async () => {
    const response = await openPayment(o.id, o.items[0]?.productName ?? `주문 ${o.id}`, o.totalAmount);
    if (!response) return;
    await confirmPayment(token, o.id, response.paymentId);
    notify(`주문 ${o.id}번 결제가 완료되었습니다.`);
  });

  // 상품마다 한 건씩 보낸다. 중간에 실패하면 앞의 환불은 끝난 채로 남고 목록이 다시 읽힌다
  const refund = (orderId, lines, { reason }) => act(async () => {
    setClaim(null);
    for (const line of lines) {
      await api(`/api/orders/${orderId}/refunds`, { method: 'POST', token, body: { ...line, reason } });
    }
    notify('취소한 상품을 환불했습니다. 배송비는 같은 가게 상품을 모두 환불하면 함께 돌려드립니다.');
  });

  const cancel = (orderId) => act(async () => {
    setCanceling(null);
    await api(`/api/orders/${orderId}/cancel`, { method: 'POST', token });
    notify('주문을 취소했습니다.');
  });

  const receive = (orderId, itemId) => window.confirm('상품을 받으셨나요? 수령확인은 되돌릴 수 없습니다.') && act(async () => {
    await api(`/api/orders/${orderId}/items/${itemId}/receive`, { method: 'POST', token });
    notify('수령확인했습니다.');
  });

  // 실패하면 쓰던 내용과 고른 사진이 남는다
  const writeReview = (body, orderId, itemId) => act(async () => {
    await api(`/api/orders/${orderId}/items/${itemId}/review`, { method: 'POST', token, body });
    setReviewing(null);
    notify('리뷰를 등록했습니다.');
  });

  const removeReview = (orderId, itemId) => window.confirm('리뷰를 삭제할까요? 사진도 함께 지워집니다.') && act(async () => {
    await api(`/api/orders/${orderId}/items/${itemId}/review`, { method: 'DELETE', token });
    notify('리뷰를 삭제했습니다.');
  });

  const requestReturn = (orderId, lines, form) => act(async () => {
    setClaim(null);
    for (const { orderItemId, quantity } of lines) {
      await api(`/api/orders/${orderId}/items/${orderItemId}/return`, { method: 'POST', token, body: { ...form, quantity } });
    }
    notify(`${RETURN_TYPE[form.type]}을 신청했습니다.`);
  });

  const [moving, setMoving] = useState(null); // 배송지를 바꾸는 중인 주문

  const changeShipping = (orderId, body) => act(async () => {
    setMoving(null);
    await api(`/api/orders/${orderId}/shipping`, { method: 'PUT', token, body });
    notify('배송지를 변경했습니다.');
  });

  const cancelReturn = (orderId, itemId) => window.confirm('반품·교환 신청을 취소할까요?') && act(async () => {
    await api(`/api/orders/${orderId}/items/${itemId}/return`, { method: 'DELETE', token });
    notify('신청을 취소했습니다.');
  });

  const paid = (o) => o.status === 'PAID' || o.status === 'PARTIAL_REFUNDED';
  const canRefund = (o, i) => paid(o) && !i.refunded && i.deliveryStatus === 'READY';
  const canReturn = (o, i) => paid(o) && !i.refunded && i.returnable && i.returnStatus !== 'REQUESTED';

  return (
    <section>
      <h2>주문내역</h2>
      {list.rows?.length === 0 && <p className="empty">주문이 없습니다.</p>}
      {list.rows?.map((o) => (
        <div className="order" key={o.id}>
          <div className="order-head">
            <span>주문번호 {o.id} · {dateTime(o.orderedAt)}</span>
            <strong className={`stamp stamp-${o.status}`}>{ORDER_STATUS[o.status] ?? o.status}</strong>
          </div>
          <table>
            <tbody>
              {o.items.map((i) => (
                <Fragment key={i.id}>
                <tr>
                  <td><a href={`#product/${i.productId}`}>{i.productName}</a></td>
                  <td className="num">{i.quantity}개{i.refundedQuantity > 0 && !i.refunded && <div className="note">{i.refundedQuantity}개 환불</div>}</td>
                  <td className="num">{won(i.amount)}</td>
                  <td>
                    {paid(o) && !i.refunded && DELIVERY_STATUS[i.deliveryStatus]}
                    {i.trackingNo && ` (송장 ${i.trackingNo})`}
                    {i.returnStatus && i.returnStatus !== 'CANCELED' && (
                      <div className="note">
                        {RETURN_TYPE[i.returnType]} {i.returnQuantity}개 {RETURN_STATUS[i.returnStatus]}
                        {i.returnReply && `: ${i.returnReply}`}
                      </div>
                    )}
                  </td>
                  <td className="actions">
                    {i.refunded && '환불'}
                    {i.returnStatus === 'REQUESTED' && !i.refunded && <button disabled={busy} onClick={() => cancelReturn(o.id, i.id)}>신청취소</button>}
                    {i.deliveryStatus === 'SHIPPED' && <button disabled={busy} onClick={() => receive(o.id, i.id)}>수령확인</button>}
                    {i.deliveryStatus === 'DELIVERED' && !i.reviewed && !i.refunded && <button onClick={() => setReviewing(reviewing === i.id ? null : i.id)}>리뷰쓰기</button>}
                    {i.reviewed && <button disabled={busy} onClick={() => removeReview(o.id, i.id)}>리뷰삭제</button>}
                  </td>
                </tr>
                {reviewing === i.id && !i.reviewed && (
                  <tr>
                    <td colSpan={5}>
                      <ReviewForm busy={busy} fail={fail} onSubmit={(body) => writeReview(body, o.id, i.id)} />
                    </td>
                  </tr>
                )}
                </Fragment>
              ))}
            </tbody>
          </table>
          {o.recipient && (
            <p className="note">
              배송지: {o.recipient}, {o.phone}, {o.address}
              {(paid(o) || o.status === 'CREATED') && o.items.every((i) => i.deliveryStatus === 'READY') && (
                <> <button type="button" className="link" onClick={() => setMoving(o)}>배송지 변경</button></>
              )}
            </p>
          )}
          <div className="total">
            {o.items.some((i) => canRefund(o, i)) && <button onClick={() => setClaim({ mode: 'refund', order: o })}>주문취소</button>}
            {o.items.some((i) => canReturn(o, i)) && <button onClick={() => setClaim({ mode: 'return', order: o })}>반품·교환 신청</button>}
            {o.status === 'CREATED' && canceling !== o.id && <button onClick={() => setCanceling(o.id)}>주문취소</button>}
            {o.status === 'CREATED' && canceling === o.id && (
              <span className="actions">
                취소할까요?
                <button disabled={busy} onClick={() => cancel(o.id)}>확인</button>
                <button onClick={() => setCanceling(null)}>아니오</button>
              </span>
            )}
            <span>
              {o.totalAmount + o.couponDiscount + o.pointsUsed > o.items.reduce((n, i) => n + i.amount, 0)
                && `배송비 ${won(o.totalAmount + o.couponDiscount + o.pointsUsed - o.items.reduce((n, i) => n + i.amount, 0))} 포함 · `}
              {o.couponDiscount + o.pointsUsed > 0 && `할인 ${won(o.couponDiscount + o.pointsUsed)} · `}
              결제금액 <strong>{won(o.totalAmount)}</strong>
            </span>
            {o.status === 'CREATED' && CAN_PAY && (
              <button className="primary" disabled={busy} onClick={() => pay(o)}>결제하기</button>
            )}
          </div>
        </div>
      ))}
      {claim && (
        <ClaimDialog mode={claim.mode} order={claim.order} token={token} busy={busy}
          items={claim.order.items.filter((i) => (claim.mode === 'refund' ? canRefund : canReturn)(claim.order, i))}
          onSubmit={(lines, form) => (claim.mode === 'refund' ? refund : requestReturn)(claim.order.id, lines, form)}
          onClose={() => setClaim(null)} />
      )}
      {moving && (
        <ShippingDialog order={moving} token={token} busy={busy}
          onSubmit={(body) => changeShipping(moving.id, body)} onClose={() => setMoving(null)} />
      )}
      <Pager {...list} />
      {list.rows?.some((o) => o.items.some((i) => i.deliveryStatus === 'SHIPPED')) && (
        <p className="note">발송 후 7일이 지나면 자동으로 수령확인됩니다.</p>
      )}
      {list.rows?.some((o) => o.status === 'CREATED') && (
        <p className="note">결제를 마치지 못한 주문은 30분(선착순 상품은 10분) 뒤 자동 취소됩니다.</p>
      )}
    </section>
  );
}
