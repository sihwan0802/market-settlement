import { Fragment, useEffect, useState } from 'react';
import { api, BusinessFields, CATEGORY, dateTime, DELIVERY_STATUS, ORDER_STATUS, Pager, PRODUCT_STATUS, RETURN_REASON, RETURN_STATUS, RETURN_TYPE, SETTLEMENT_STATUS, Table, usePage, won } from './common.jsx';

function ShippingPolicy({ token, run, fail, notify }) {
  const [policy, setPolicy] = useState(null);
  useEffect(() => {
    api('/api/seller/shipping-policy', { token }).then(setPolicy).catch(fail);
  }, [token]);
  if (!policy) return null;

  const save = (e) => {
    e.preventDefault();
    const f = Object.fromEntries(new FormData(e.target));
    run(async () => {
      await api('/api/seller/shipping-policy', {
        method: 'PUT', token, body: { shippingFee: Number(f.shippingFee), freeShippingOver: Number(f.freeShippingOver) },
      });
      notify('배송비를 저장했습니다.');
    });
  };

  return (
    <section>
      <h2>배송비 설정</h2>
      <form className="inline" onSubmit={save}>
        <label>배송비<input name="shippingFee" type="number" min={0} max={100000} defaultValue={policy.shippingFee} required /></label>
        <label>무료 기준 금액 (0이면 없음)<input name="freeShippingOver" type="number" min={0} max={10000000} defaultValue={policy.freeShippingOver} required /></label>
        <button>저장</button>
      </form>
    </section>
  );
}

const newOption = () => ({ key: crypto.randomUUID(), name: '', extraPrice: 0, stock: 0 });
const toOption = ({ id, name, extraPrice, stock }) => ({ id, name, extraPrice: Number(extraPrice), stock: Number(stock) });

function OptionRows({ rows, setRows }) {
  const set = (key, patch) => setRows(rows.map((r) => (r.key === key ? { ...r, ...patch } : r)));
  const input = (r, field, props) => (
    <input required value={r[field]} onChange={(e) => set(r.key, { [field]: e.target.value })} {...props} />
  );
  return (
    <>
      {rows.map((r) => (
        <div className="option-row" key={r.key}>
          <label>옵션명{input(r, 'name', { maxLength: 50, placeholder: '블랙/L' })}</label>
          <label>추가금{input(r, 'extraPrice', { type: 'number', min: 0 })}</label>
          <label>재고{input(r, 'stock', { type: 'number', min: 0 })}</label>
          <button type="button" onClick={() => setRows(rows.filter((x) => x !== r))}>빼기</button>
        </div>
      ))}
      <button type="button" onClick={() => setRows([...rows, newOption()])}>옵션 추가</button>
    </>
  );
}

// 옵션 상품의 재고는 합계라서 어느 옵션이 떨어졌는지 함께 보여준다
function OptionStock({ product, fail }) {
  const [rows, setRows] = useState([]);
  useEffect(() => {
    api(`/api/products/${product.id}/options`).then(setRows).catch(fail);
  }, [product]); // 목록을 다시 읽으면 함께 갱신
  return rows.length > 0 && <div className="note">{rows.map((o) => `${o.name} ${o.stock}`).join(' · ')}</div>;
}

// 옵션 상품의 재고는 옵션 합계라서 여기서는 고치지 않는다
function StockCell({ product, fail, children }) {
  const [hasOptions, setHasOptions] = useState(false);
  useEffect(() => {
    api(`/api/products/${product.id}/options`).then((rows) => setHasOptions(rows.length > 0)).catch(fail);
  }, [product.id]);
  return hasOptions ? <span className="note">옵션별로 아래에서 고치세요 (합계 {product.stock})</span> : children;
}

function Options({ product, token, run, fail, notify, onClose }) {
  const [rows, setRows] = useState(null);
  const load = () => api(`/api/products/${product.id}/options`)
    .then((list) => setRows(list.map((o) => ({ ...o, key: o.id })))).catch(fail);
  useEffect(() => {
    load();
  }, [product.id]);
  if (!rows) return null;

  const save = (e) => {
    e.preventDefault();
    run(async () => {
      const options = rows.map(toOption);
      await api(`/api/products/${product.id}/options`, { method: 'PUT', token, body: { options } });
      await load();
      notify('옵션을 저장했습니다.');
    });
  };

  return (
    <form onSubmit={save}>
      <h3>{product.name} 옵션</h3>
      <p className="note">옵션이 있으면 재고는 옵션별로 관리합니다. 추가금은 상품 가격에 더해집니다.</p>
      <OptionRows rows={rows} setRows={setRows} />
      <p className="actions">
        <button className="primary">옵션 저장</button>
        <button type="button" onClick={onClose}>닫기</button>
      </p>
    </form>
  );
}

// 입점 승인 전에는 상품 관리 대신 신청 상태를 보여준다
export function SellerProducts(props) {
  const { token, run, fail, notify } = props;
  const [application, setApplication] = useState(null);
  const load = () => api('/api/seller/application', { token }).then(setApplication).catch(fail);
  useEffect(() => { load(); }, [token]);

  const resubmit = (e) => {
    e.preventDefault();
    const body = Object.fromEntries(new FormData(e.target));
    run(async () => {
      await api('/api/seller/application', { method: 'PUT', token, body });
      await load();
      notify('다시 신청했습니다.');
    });
  };

  if (!application) return null;
  if (application.status === 'APPROVED') return props.register ? <ProductRegister {...props} /> : <ProductManager {...props} />;
  return (
    <section>
      <h2>입점 신청</h2>
      {application.status === 'PENDING' ? (
        <p>심사 중입니다. 승인되면 알림으로 알려 드리고, 그때부터 상품을 등록할 수 있습니다.</p>
      ) : (
        <>
          <p>반려되었습니다. 사유: {application.rejectReason}</p>
          <form className="stack" onSubmit={resubmit}>
            <BusinessFields defaults={application} />
            <button className="primary">다시 신청</button>
          </form>
        </>
      )}
    </section>
  );
}

// 고른 파일이 있으면 먼저 올리고 그 주소를 쓴다
async function upload(file, token) {
  if (!file?.size) return undefined;
  if (file.size > 2 * 1024 * 1024) throw new Error('사진은 2MB까지 올릴 수 있습니다');
  const body = new FormData();
  body.append('file', file);
  return (await api('/api/seller/images', { method: 'POST', token, body })).url;
}

const categoryOptions = Object.entries(CATEGORY).map(([value, label]) => <option key={value} value={value}>{label}</option>);

function ProductRegister({ token, run, notify }) {
  const [options, setOptions] = useState([]); // 비어 있으면 옵션 없는 상품
  const [flashSale, setFlashSale] = useState(false);

  const create = (e) => {
    e.preventDefault();
    const form = e.target;
    const { photo, ...f } = Object.fromEntries(new FormData(form));
    run(async () => {
      const rows = options.map(toOption);
      // 등록한 뒤 옵션 저장에서 걸리지 않게 겹치는 이름은 먼저 막는다
      if (new Set(rows.map((o) => o.name.trim())).size < rows.length) throw new Error('옵션 이름이 겹칩니다');
      const imageUrl = await upload(photo, token);
      const stock = rows.length ? rows.reduce((sum, o) => sum + o.stock, 0) : Number(f.stock);
      const { id } = await api('/api/products', {
        method: 'POST', token, body: { ...f, imageUrl, price: Number(f.price), stock, flashSale },
      });
      form.reset();
      setOptions([]);
      setFlashSale(false);
      if (rows.length) {
        await api(`/api/products/${id}/options`, { method: 'PUT', token, body: { options: rows } }).catch((err) => {
          throw new Error(`상품은 등록됐지만 옵션을 저장하지 못했습니다. 상품관리에서 다시 넣어 주세요. (${err.message})`);
        });
      }
      notify('상품을 등록했습니다.');
    });
  };

  return (
    <section>
      <h2>상품 등록</h2>
      <form className="inline" onSubmit={create}>
        <label>상품명<input name="name" maxLength={200} required /></label>
        <label>카테고리<select name="category" defaultValue="ETC">{categoryOptions}</select></label>
        <label>가격<input name="price" type="number" min={1} required /></label>
        <label className="full"><input type="checkbox" checked={flashSale} onChange={(e) => { setFlashSale(e.target.checked); setOptions([]); }} /> 선착순 상품 (재고를 서버가 선점해 초과 판매를 막습니다. 옵션은 둘 수 없습니다)</label>
        {!options.length && <label>재고<input name="stock" type="number" min={0} required /></label>}
        <label className="full">상품 사진 (선택, JPG·PNG·WEBP 2MB까지)<input name="photo" type="file" accept="image/jpeg,image/png,image/webp" /></label>
        <label className="full">설명 (선택)<textarea name="description" maxLength={2000} rows={4} /></label>
        {!flashSale && <div className="full">
          <p className="note">사이즈·색상처럼 골라야 하는 상품이면 옵션을 추가하세요. 재고는 옵션별로 적습니다.</p>
          <OptionRows rows={options} setRows={setOptions} />
        </div>}
        <button className="primary">등록</button>
      </form>
    </section>
  );
}

function ProductManager({ token, run, fail, notify }) {
  const [category, setCategory] = useState('');
  const list = usePage('/api/seller/products' + (category ? `?category=${category}` : ''), { token, fail });
  const [editing, setEditing] = useState(null);
  const [removing, setRemoving] = useState(null);

  const save = (e) => {
    e.preventDefault();
    run(async () => {
      const { id, name, price, stock, status, description, category, photo } = editing;
      const imageUrl = (await upload(photo, token)) ?? editing.imageUrl;
      await api(`/api/products/${id}`, {
        method: 'PUT', token, body: { name, price: Number(price), stock: Number(stock), status, description, imageUrl, category },
      });
      setEditing(null);
      list.reload();
      notify('상품을 수정했습니다.');
    });
  };

  const remove = (id) => run(async () => {
    await api(`/api/products/${id}`, { method: 'DELETE', token });
    setRemoving(null);
    list.reload();
    notify('상품을 삭제했습니다.');
  });

  // 표 안에는 form을 둘 수 없어서 입력에 form="edit"로 연결한다
  const field = (key, props) => (
    <input form="edit" required value={editing[key]} onChange={(e) => setEditing({ ...editing, [key]: e.target.value })} {...props} />
  );

  return (
    <>
      <ShippingPolicy token={token} run={run} fail={fail} notify={notify} />
      <section>
        <h2>내 상품</h2>
        <label className="inline">카테고리
          <select value={category} onChange={(e) => { setCategory(e.target.value); list.setPage(0); }}>
            <option value="">전체</option>{categoryOptions}
          </select>
        </label>
        <form id="edit" onSubmit={save} />
        <Table head={['상품명', '가격', '재고', '상태', '']} rows={list.rows} empty="등록한 상품이 없습니다.">
          {(p) => (editing?.id === p.id ? (
            <Fragment key={p.id}>
            <tr>
              <td>
                {field('name', { maxLength: 200, 'aria-label': '상품명' })}
                <select value={editing.category} aria-label="카테고리" onChange={(e) => setEditing({ ...editing, category: e.target.value })}>{categoryOptions}</select>
                <input type="file" accept="image/jpeg,image/png,image/webp" aria-label="새 상품 사진" onChange={(e) => setEditing({ ...editing, photo: e.target.files[0] })} />
                <textarea form="edit" maxLength={2000} rows={3} placeholder="설명" aria-label="설명" value={editing.description}
                  onChange={(e) => setEditing({ ...editing, description: e.target.value })} />
              </td>
              <td>{field('price', { type: 'number', min: 1, 'aria-label': '가격' })}</td>
              <td><StockCell product={p} fail={fail}>{field('stock', { type: 'number', min: 0, 'aria-label': '재고' })}</StockCell></td>
              <td>
                <select value={editing.status} aria-label="상태" onChange={(e) => setEditing({ ...editing, status: e.target.value })}>
                  {Object.entries(PRODUCT_STATUS).map(([value, label]) => <option key={value} value={value}>{label}</option>)}
                </select>
              </td>
              <td className="actions" key="edit">
                <button form="edit">저장</button>
                <button type="button" onClick={() => setEditing(null)}>취소</button>
              </td>
            </tr>
            {!p.flashSale && (
              <tr>
                <td colSpan={5}>
                  <Options product={p} token={token} run={run} fail={fail}
                    notify={(text) => { list.reload(); notify(text); }} onClose={() => setEditing(null)} />
                </td>
              </tr>
            )}
            </Fragment>
          ) : (
            <tr key={p.id}>
              <td>{p.name}{p.flashSale && <div className="note">선착순</div>}</td>
              <td className="num">{won(p.price)}</td>
              <td className="num">{p.stock}<OptionStock product={p} fail={fail} /></td>
              <td>{PRODUCT_STATUS[p.status] ?? p.status}</td>
              <td className="actions" key="view">
                {removing === p.id ? (
                  <>
                    삭제할까요?
                    <button onClick={() => remove(p.id)}>확인</button>
                    <button onClick={() => setRemoving(null)}>취소</button>
                  </>
                ) : (
                  <>
                    <button type="button" onClick={() => setEditing({ ...p })}>수정</button>
                    <button onClick={() => setRemoving(p.id)}>삭제</button>
                  </>
                )}
              </td>
            </tr>
          ))}
        </Table>
        <Pager {...list} />
      </section>
    </>
  );
}

export function SellerSales({ token, run, fail, notify }) {
  const [filter, setFilter] = useState({ delivery: '', from: '', to: '' });
  const query = new URLSearchParams(Object.entries(filter).filter(([, v]) => v)).toString();
  const list = usePage('/api/seller/orders' + (query && `?${query}`), { token, fail });
  const change = (e) => {
    setFilter({ ...filter, [e.target.name]: e.target.value });
    list.setPage(0);
  };

  const ship = (e, itemId) => {
    e.preventDefault();
    const trackingNo = new FormData(e.target).get('trackingNo') || null;
    if (!window.confirm(`발송 처리할까요? ${trackingNo ? `송장번호 ${trackingNo}` : '송장번호 없이 처리합니다.'}`)) return;
    run(async () => {
      await api(`/api/seller/orders/items/${itemId}/ship`, { method: 'POST', token, body: { trackingNo } });
      list.reload();
      notify('발송 처리했습니다.');
    });
  };

  const refund = (itemId, remaining) => {
    let quantity = remaining;
    if (remaining > 1) {
      const answer = window.prompt(`몇 개를 환불할까요? (1~${remaining})`, String(remaining));
      if (answer === null) return;
      quantity = Number(answer);
      if (!Number.isInteger(quantity) || quantity < 1 || quantity > remaining) return fail(new Error(`1에서 ${remaining} 사이 숫자를 적어 주세요.`));
    }
    const reason = window.prompt('구매자에게 환불합니다. 사유를 적어 주세요. (예: 품절)\n재고는 되돌리지 않습니다.')?.trim();
    if (!reason) return;
    run(async () => {
      await api(`/api/seller/orders/items/${itemId}/refund`, { method: 'POST', token, body: { reason, quantity } });
      list.reload();
      notify('환불했습니다.');
    });
  };

  return (
    <section>
      <h2>판매내역</h2>
      <div className="inline">
        <label>배송
          <select name="delivery" value={filter.delivery} onChange={change}>
            <option value="">전체</option>
            <option value="READY">발송 대기</option>
            <option value="SHIPPED">배송중</option>
            <option value="DELIVERED">수령완료</option>
          </select>
        </label>
        <label>주문일 <input type="date" name="from" value={filter.from} max={filter.to || undefined} onChange={change} /></label>
        <label>~ <input type="date" name="to" value={filter.to} min={filter.from || undefined} onChange={change} /></label>
      </div>
      <Table head={['주문', '상품명', '수량', '금액', '배송지', '배송']} rows={list.rows} empty="판매 내역이 없습니다.">
        {(l) => (
          <tr key={l.itemId}>
            <td>{l.orderId}번<br />{dateTime(l.orderedAt)}<br />{ORDER_STATUS[l.status] ?? l.status}</td>
            <td>{l.productName}</td>
            <td className="num">{l.quantity}{l.refundedQuantity > 0 && !l.refunded && <div className="note">{l.refundedQuantity}개 환불</div>}</td>
            <td className="num">{won(l.amount)}</td>
            <td>{l.recipient ? <>{l.recipient}, {l.phone}<br />{l.address}</> : '없음'}</td>
            <td>
              {l.refunded && '환불'}
              {!l.refunded && l.deliveryStatus !== 'READY' && DELIVERY_STATUS[l.deliveryStatus]}
              {l.trackingNo && ` (${l.trackingNo})`}
              {!l.refunded && l.deliveryStatus === 'READY' && l.recipient && (
                <form className="inline" onSubmit={(e) => ship(e, l.itemId)}>
                  <input name="trackingNo" maxLength={50} placeholder="송장번호(선택)" aria-label="송장번호" />
                  <button>발송</button>
                </form>
              )}
              {!l.refunded && l.deliveryStatus === 'READY' && <button type="button" onClick={() => refund(l.itemId, l.quantity - l.refundedQuantity)}>환불</button>}
            </td>
          </tr>
        )}
      </Table>
      <Pager {...list} />
    </section>
  );
}

export function SellerReturns({ token, run, fail, notify }) {
  const list = usePage('/api/seller/returns', { token, fail });

  const act = (path, body, done) => run(async () => {
    try {
      await api(`/api/seller/returns/${path}`, { method: 'POST', token, body });
      notify(done);
    } finally {
      list.reload();
    }
  });
  const complete = (e, r) => {
    e.preventDefault();
    const trackingNo = new FormData(e.target).get('trackingNo') || null;
    if (!window.confirm(r.type === 'RETURN' ? '상품을 회수하셨나요? 환불은 되돌릴 수 없습니다.' : '상품을 회수하셨나요? 재발송 처리합니다.')) return;
    act(`${r.id}/complete`, { trackingNo }, r.type === 'RETURN' ? '환불했습니다.' : '재발송 처리했습니다.');
  };
  const reject = (e, id) => {
    e.preventDefault();
    const body = Object.fromEntries(new FormData(e.target));
    if (!window.confirm('이 신청을 거절할까요?')) return;
    act(`${id}/reject`, body, '신청을 거절했습니다.');
  };

  return (
    <section>
      <h2>반품·교환</h2>
      {list.rows?.length === 0 && <p className="empty">받은 신청이 없습니다.</p>}
      <ul className="posts">
        {list.rows?.map((r) => (
          <li key={r.id}>
            <p className="note">주문 {r.orderId}번 · {dateTime(r.requestedAt)} · {RETURN_TYPE[r.type]} {RETURN_STATUS[r.status]}</p>
            <p>{r.productName} {r.quantity}개 · {won(r.amount)}</p>
            <p>{RETURN_REASON[r.reason]}: {r.detail}</p>
            {r.recipient && <p className="note">{r.recipient}, {r.phone}, {r.address}</p>}
            {r.returnFee > 0 && <p className="note">반품 배송비 {won(r.returnFee)}을 빼고 환불합니다.</p>}
            {r.reply && <p className="answer">거절 사유: {r.reply}</p>}
            {r.status === 'REQUESTED' && (
              <>
                <form className="inline" onSubmit={(e) => complete(e, r)}>
                  {r.type === 'EXCHANGE' && <input name="trackingNo" maxLength={50} placeholder="재발송 송장번호(선택)" aria-label="재발송 송장번호" />}
                  <button className="primary">{r.type === 'RETURN' ? '회수 확인 후 환불' : '회수 확인 후 재발송'}</button>
                </form>
                <form className="inline" onSubmit={(e) => reject(e, r.id)}>
                  <input name="reply" maxLength={500} placeholder="거절 사유" aria-label="거절 사유" required />
                  <button>거절</button>
                </form>
              </>
            )}
          </li>
        ))}
      </ul>
      <Pager {...list} />
    </section>
  );
}

export function SellerQuestions({ token, run, fail, notify }) {
  const list = usePage('/api/seller/questions', { token, fail });

  const answer = (e, id) => {
    e.preventDefault();
    const body = Object.fromEntries(new FormData(e.target));
    run(async () => {
      await api(`/api/seller/questions/${id}/answer`, { method: 'PUT', token, body });
      list.reload();
      notify('답변을 등록했습니다.');
    });
  };

  return (
    <section>
      <h2>상품 문의</h2>
      {list.rows?.length === 0 && <p className="empty">받은 문의가 없습니다.</p>}
      <ul className="posts">
        {list.rows?.map((q) => (
          <li key={q.id}>
            <p className="note"><a href={`#product/${q.productId}`}>{q.productName}</a> · {q.author} · {dateTime(q.createdAt)}</p>
            <p>{q.content}</p>
            {/* key에 답변 시각을 넣어, 저장 뒤 입력칸이 새 답변으로 다시 만들어지게 한다 */}
            <form key={q.answeredAt ?? 'new'} className="stack post-form" onSubmit={(e) => answer(e, q.id)}>
              <label>답변<textarea name="content" maxLength={1000} rows={2} defaultValue={q.answer ?? ''} required /></label>
              <button>{q.answer ? '답변 수정' : '답변 등록'}</button>
            </form>
          </li>
        ))}
      </ul>
      <Pager {...list} />
    </section>
  );
}

// 엑셀이 한글을 깨뜨리지 않도록 BOM을 붙인다. 값은 날짜·숫자·상태뿐이라 따옴표 처리는 필요 없다
function downloadSettlements(rows) {
  const lines = [
    ['날짜', '매출', '환불', '배송비', '수수료율', '수수료', '정산액', '상태'],
    ...rows.map((s) => [s.settleDate, s.grossSales, s.refundAmount, s.shippingAmount, s.feeRate, s.feeAmount, s.netAmount, SETTLEMENT_STATUS[s.status] ?? s.status]),
  ];
  const url = URL.createObjectURL(new Blob(['\uFEFF' + lines.map((l) => l.join(',')).join('\r\n')], { type: 'text/csv;charset=utf-8' }));
  Object.assign(document.createElement('a'), { href: url, download: `정산내역_${rows[0].settleDate}.csv` }).click();
  URL.revokeObjectURL(url);
}

export function Settlements({ token, fail }) {
  const [rows, setRows] = useState(null);

  useEffect(() => {
    api('/api/seller/settlements', { token }).then(setRows).catch(fail);
  }, [token]);

  return (
    <section>
      <h2>정산내역</h2>
      {rows?.length > 0 && <button type="button" onClick={() => downloadSettlements(rows)}>CSV 내려받기 (최근 60건)</button>}
      <Table head={['날짜', '매출', '환불', '배송비', '수수료', '정산액', '상태']} rows={rows} empty="정산 내역이 없습니다.">
        {(s) => (
          <tr key={s.id}>
            <td>{s.settleDate}</td>
            <td className="num">{won(s.grossSales)}</td>
            <td className="num">{won(s.refundAmount)}</td>
            <td className="num">{won(s.shippingAmount)}</td>
            <td className="num">{won(s.feeAmount)}</td>
            <td className="num">{won(s.netAmount)}</td>
            <td>{SETTLEMENT_STATUS[s.status] ?? s.status}</td>
          </tr>
        )}
      </Table>
      <p className="note">구매자가 수령확인한 상품(발송 7일 뒤 자동 확인)이 매일 01:00에 정산됩니다. 발송 전 취소는 정산에 나타나지 않습니다.</p>
    </section>
  );
}
