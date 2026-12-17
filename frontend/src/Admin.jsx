import { Fragment, useEffect, useState } from 'react';
import { api, couponText, dateTime, DELIVERY_STATUS, ORDER_STATUS, Pager, RETURN_REASON, RETURN_TYPE, SETTLEMENT_STATUS, Table, usePage, won } from './common.jsx';

const REFUND_STATUS = { REQUESTED: '처리중', COMPLETED: '완료', FAILED: '실패' };

const SELLER_STATUS = { PENDING: '심사 대기', APPROVED: '승인', REJECTED: '반려' };

export function AdminSellers({ token, run, fail, notify }) {
  const [status, setStatus] = useState('PENDING');
  const list = usePage(`/api/admin/sellers?status=${status}`, { token, fail });
  const [rejecting, setRejecting] = useState(null);

  const send = (id, action, body, done) => run(async () => {
    await api(`/api/admin/sellers/${id}/${action}`, { method: 'POST', token, body });
    setRejecting(null);
    list.reload();
    notify(done);
  });
  const reject = (e) => {
    e.preventDefault();
    send(rejecting, 'reject', Object.fromEntries(new FormData(e.target)), '반려했습니다.');
  };

  return (
    <section>
      <h2>입점 심사</h2>
      <label>상태
        <select value={status} onChange={(e) => { setStatus(e.target.value); list.setPage(0); setRejecting(null); }}>
          {Object.entries(SELLER_STATUS).map(([value, label]) => <option key={value} value={value}>{label}</option>)}
        </select>
      </label>
      <Table head={['가게', '사업자번호', '대표자', '연락처', '이메일', '신청일', '']} rows={list.rows} empty="신청이 없습니다.">
        {(s) => (
          <Fragment key={s.id}>
            <tr>
              <td>{s.storeName}</td>
              <td>{s.businessNumber}</td>
              <td>{s.representative}</td>
              <td>{s.phone}</td>
              <td>{s.email}</td>
              <td>{dateTime(s.createdAt)}</td>
              <td className="actions">
                {s.status === 'PENDING' && (
                  <>
                    <button onClick={() => window.confirm(`${s.storeName} 가게의 입점을 승인할까요?`) && send(s.id, 'approve', undefined, '승인했습니다.')}>승인</button>
                    <button onClick={() => setRejecting(rejecting === s.id ? null : s.id)} aria-expanded={rejecting === s.id}>반려</button>
                  </>
                )}
                {s.status === 'REJECTED' && s.rejectReason}
              </td>
            </tr>
            {rejecting === s.id && (
              <tr>
                <td colSpan={7}>
                  <form className="stack" onSubmit={reject}>
                    <label>반려 사유 (판매자에게 보입니다)<textarea name="reason" maxLength={200} rows={3} required autoFocus /></label>
                    <button className="primary">반려하기</button>
                  </form>
                </td>
              </tr>
            )}
          </Fragment>
        )}
      </Table>
      <Pager {...list} />
    </section>
  );
}

/** 사유를 받아 보내는 한 줄 입력. 회원 정지와 상품 숨기기에서 같이 쓴다 */
function ReasonForm({ label, onSubmit }) {
  return (
    <form className="inline" onSubmit={(e) => { e.preventDefault(); onSubmit(new FormData(e.target).get('reason')); }}>
      <label>{label}<input name="reason" maxLength={200} required autoFocus /></label>
      <button className="primary">확인</button>
    </form>
  );
}

export function AdminMembers({ token, run, fail, notify }) {
  const [q, setQ] = useState('');
  const list = usePage(`/api/admin/members${q ? `?q=${encodeURIComponent(q)}` : ''}`, { token, fail });
  const [target, setTarget] = useState(null);

  const send = (id, action, body, done) => run(async () => {
    await api(`/api/admin/members/${id}/${action}`, { method: 'POST', token, body });
    setTarget(null);
    list.reload();
    notify(done);
  });

  return (
    <section>
      <h2>회원 관리</h2>
      <form className="inline" onSubmit={(e) => { e.preventDefault(); setQ(new FormData(e.target).get('q')); list.setPage(0); }}>
        <input name="q" placeholder="이메일 또는 이름" aria-label="회원 검색" defaultValue={q} />
        <button>검색</button>
      </form>
      <Table head={['번호', '이메일', '이름', '역할', '가입일', '상태', '']} rows={list.rows} empty="회원이 없습니다.">
        {(m) => (
          <Fragment key={m.id}>
            <tr>
              <td>{m.id}</td>
              <td>{m.email}</td>
              <td>{m.name}</td>
              <td>{{ BUYER: '구매자', SELLER: '판매자', ADMIN: '관리자' }[m.role]}</td>
              <td>{dateTime(m.createdAt)}</td>
              <td>{m.suspendedAt ? `정지 (${m.suspendReason})` : '정상'}</td>
              <td className="actions">
                {m.suspendedAt
                  ? <button onClick={() => window.confirm(`${m.email} 정지를 풀까요?`) && send(m.id, 'unsuspend', undefined, '정지를 풀었습니다.')}>정지 해제</button>
                  : m.role !== 'ADMIN' && <button onClick={() => setTarget(target === m.id ? null : m.id)} aria-expanded={target === m.id}>정지</button>}
              </td>
            </tr>
            {target === m.id && (
              <tr><td colSpan={7}><ReasonForm label="정지 사유" onSubmit={(reason) => send(m.id, 'suspend', { reason }, '정지했습니다.')} /></td></tr>
            )}
          </Fragment>
        )}
      </Table>
      <Pager {...list} />
    </section>
  );
}

export function AdminProducts({ token, run, fail, notify }) {
  const [q, setQ] = useState('');
  const list = usePage(`/api/admin/products${q ? `?q=${encodeURIComponent(q)}` : ''}`, { token, fail });
  const [target, setTarget] = useState(null);

  const send = (id, action, body, done) => run(async () => {
    await api(`/api/admin/products/${id}/${action}`, { method: 'POST', token, body });
    setTarget(null);
    list.reload();
    notify(done);
  });

  return (
    <section>
      <h2>상품 관리</h2>
      <form className="inline" onSubmit={(e) => { e.preventDefault(); setQ(new FormData(e.target).get('q')); list.setPage(0); }}>
        <input name="q" placeholder="상품명" aria-label="상품 검색" defaultValue={q} />
        <button>검색</button>
      </form>
      <Table head={['번호', '상품', '가게', '상태', '']} rows={list.rows} empty="상품이 없습니다.">
        {(p) => (
          <Fragment key={p.id}>
            <tr>
              <td>{p.id}</td>
              <td>{p.blocked ? p.name : <a href={`#product/${p.id}`}><u>{p.name}</u></a>}</td>
              <td>{p.storeName}</td>
              <td>{p.blocked ? `관리자가 숨김 (${p.blockReason})` : { ON_SALE: '판매중', SOLD_OUT: '품절', HIDDEN: '판매자가 숨김' }[p.status]}</td>
              <td className="actions">
                {p.blocked
                  ? <button onClick={() => window.confirm(`${p.name} 상품의 숨김을 해제할까요? 숨기기 전 상태로 돌아갑니다.`) && send(p.id, 'unblock', undefined, '숨김을 해제했습니다.')}>숨김 해제</button>
                  : <button onClick={() => setTarget(target === p.id ? null : p.id)} aria-expanded={target === p.id}>숨기기</button>}
              </td>
            </tr>
            {target === p.id && (
              <tr><td colSpan={5}><ReasonForm label="숨기는 사유 (판매자에게 알림)" onSubmit={(reason) => send(p.id, 'block', { reason }, '상품을 숨겼습니다.')} /></td></tr>
            )}
          </Fragment>
        )}
      </Table>
      <Pager {...list} />
    </section>
  );
}

const REPORT_REASON = { FAKE: '허위·과장', ILLEGAL: '불법·금지', SPAM: '스팸', ETC: '기타' };

export function AdminReports({ token, run, fail, notify }) {
  const list = usePage('/api/admin/reports?status=OPEN', { token, fail });
  const [target, setTarget] = useState(null);

  const send = (id, action, body, done) => run(async () => {
    await api(`/api/admin/reports/${id}/${action}`, { method: 'POST', token, body });
    setTarget(null);
    list.reload();
    notify(done);
  });

  return (
    <section>
      <h2>상품 신고</h2>
      <Table head={['신고일', '상품', '가게', '사유', '내용', '신고자', '이 상품 신고', '']} rows={list.rows} empty="처리할 신고가 없습니다.">
        {(r) => (
          <Fragment key={r.id}>
            <tr>
              <td>{dateTime(r.createdAt)}</td>
              <td><a href={`#product/${r.productId}`}><u>{r.productName}</u></a></td>
              <td>{r.storeName}</td>
              <td>{REPORT_REASON[r.reason]}</td>
              <td>{r.detail}</td>
              <td>{r.reporterEmail}</td>
              <td className="num">{r.reportCount}건</td>
              <td className="actions">
                <button onClick={() => setTarget(target === r.id ? null : r.id)} aria-expanded={target === r.id}>숨기기</button>
                <button onClick={() => window.confirm('조치 없이 기각할까요?') && send(r.id, 'dismiss', undefined, '기각했습니다.')}>기각</button>
              </td>
            </tr>
            {target === r.id && (
              <tr><td colSpan={8}><ReasonForm label="숨기는 사유 (판매자에게 알림)" onSubmit={(reason) => send(r.id, 'block', { reason }, '상품을 숨기고 신고를 닫았습니다.')} /></td></tr>
            )}
          </Fragment>
        )}
      </Table>
      <Pager {...list} />
    </section>
  );
}

export function AdminNotices({ token, run, fail, notify }) {
  const list = usePage('/api/notices', { token, fail });
  const [editing, setEditing] = useState(null); // 수정 중인 공지, 새 글이면 {}

  const save = (e) => {
    e.preventDefault();
    const body = Object.fromEntries(new FormData(e.target));
    run(async () => {
      await api(editing.id ? `/api/admin/notices/${editing.id}` : '/api/admin/notices', { method: editing.id ? 'PUT' : 'POST', token, body });
      setEditing(null);
      list.reload();
      notify('공지를 저장했습니다.');
    });
  };
  const remove = (n) => window.confirm(`"${n.title}" 공지를 지울까요?`) && run(async () => {
    await api(`/api/admin/notices/${n.id}`, { method: 'DELETE', token });
    list.reload();
  });

  return (
    <section>
      <h2>공지 관리</h2>
      {editing ? (
        <form className="stack" onSubmit={save}>
          <label>제목<input name="title" maxLength={100} defaultValue={editing.title} required autoFocus /></label>
          <label>내용<textarea name="body" maxLength={2000} rows={6} defaultValue={editing.body} required /></label>
          <button className="primary">저장</button>
        </form>
      ) : <button onClick={() => setEditing({})}>새 공지</button>}
      <Table head={['등록일', '제목', '']} rows={list.rows} empty="공지가 없습니다.">
        {(n) => (
          <tr key={n.id}>
            <td>{dateTime(n.createdAt)}</td>
            <td>{n.title}</td>
            <td className="actions"><button onClick={() => setEditing(n)}>수정</button><button onClick={() => remove(n)}>삭제</button></td>
          </tr>
        )}
      </Table>
      <Pager {...list} />
    </section>
  );
}

export function AdminInquiries({ token, run, fail, notify }) {
  const list = usePage('/api/admin/inquiries?status=OPEN', { token, fail });
  const [target, setTarget] = useState(null);

  const answer = (e, id) => {
    e.preventDefault();
    const body = Object.fromEntries(new FormData(e.target));
    run(async () => {
      await api(`/api/admin/inquiries/${id}/answer`, { method: 'POST', token, body });
      setTarget(null);
      list.reload();
      notify('답변했습니다.');
    });
  };

  return (
    <section>
      <h2>고객 문의</h2>
      <Table head={['등록일', '회원', '제목', '내용', '']} rows={list.rows} empty="답변할 문의가 없습니다.">
        {(i) => (
          <Fragment key={i.id}>
            <tr>
              <td>{dateTime(i.createdAt)}</td>
              <td>{i.email}</td>
              <td>{i.title}</td>
              <td>{i.body}</td>
              <td className="actions"><button onClick={() => setTarget(target === i.id ? null : i.id)} aria-expanded={target === i.id}>답변</button></td>
            </tr>
            {target === i.id && (
              <tr>
                <td colSpan={5}>
                  <form className="stack" onSubmit={(e) => answer(e, i.id)}>
                    <label>답변<textarea name="answer" maxLength={1000} rows={3} required autoFocus /></label>
                    <button className="primary">답변하기</button>
                  </form>
                </td>
              </tr>
            )}
          </Fragment>
        )}
      </Table>
      <Pager {...list} />
    </section>
  );
}

export function AdminCoupons({ token, run, fail, notify }) {
  const [rows, setRows] = useState(null);
  const [type, setType] = useState('FIXED');
  const load = () => api('/api/admin/coupons', { token }).then(setRows).catch(fail);
  useEffect(() => { load(); }, [token]);

  const create = (e) => {
    e.preventDefault();
    const form = e.target;
    const f = Object.fromEntries(new FormData(form));
    run(async () => {
      await api('/api/admin/coupons', {
        method: 'POST', token,
        body: {
          ...f, value: Number(f.value), maxDiscount: Number(f.maxDiscount || 0),
          minOrderAmount: Number(f.minOrderAmount || 0), maxIssue: Number(f.maxIssue || 0),
        },
      });
      form.reset();
      setType('FIXED');
      await load();
      notify('쿠폰을 만들었습니다.');
    });
  };

  const toggle = (c) => window.confirm(`${c.name} 쿠폰을 ${c.active ? '중지할까요?' : '다시 열까요?'}`) && run(async () => {
    await api(`/api/admin/coupons/${c.id}/active`, { method: 'PUT', token, body: { active: !c.active } });
    await load();
  });

  return (
    <>
      <section>
        <h2>쿠폰 만들기</h2>
        <form className="inline" onSubmit={create}>
          <label>코드 (영문·숫자)<input name="code" maxLength={30} pattern="[A-Za-z0-9]{4,30}" required /></label>
          <label>이름<input name="name" maxLength={100} required /></label>
          <label>종류
            <select name="discountType" value={type} onChange={(e) => setType(e.target.value)}>
              <option value="FIXED">정액 (원)</option>
              <option value="PERCENT">정률 (%)</option>
            </select>
          </label>
          <label>{type === 'FIXED' ? '할인 금액' : '할인율'}<input name="value" type="number" min={1} max={type === 'FIXED' ? 10000000 : 100} required /></label>
          {type === 'PERCENT' && <label>최대 할인 (0이면 없음)<input name="maxDiscount" type="number" min={0} defaultValue={0} /></label>}
          <label>최소 주문금액<input name="minOrderAmount" type="number" min={0} defaultValue={0} /></label>
          <label>만료일<input name="expiresOn" type="date" required /></label>
          <label>발급 수량 (0이면 제한 없음)<input name="maxIssue" type="number" min={0} defaultValue={0} /></label>
          <button className="primary">만들기</button>
        </form>
      </section>
      <section>
        <h2>쿠폰 목록</h2>
        <Table head={['코드', '이름', '혜택', '만료', '발급', '상태', '']} rows={rows} empty="만든 쿠폰이 없습니다.">
          {(c) => (
            <tr key={c.id}>
              <td>{c.code}</td>
              <td>{c.name}</td>
              <td>{couponText(c)}</td>
              <td>{dateTime(c.expiresAt)}</td>
              <td className="num">{c.issued}{c.maxIssue ? ` / ${c.maxIssue}` : ''}</td>
              <td>{c.active ? '사용 가능' : '중지'}</td>
              <td className="actions"><button onClick={() => toggle(c)}>{c.active ? '중지' : '다시 열기'}</button></td>
            </tr>
          )}
        </Table>
      </section>
    </>
  );
}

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

  const approve = (s) => window.confirm(`${s.storeName} ${s.settleDate} 정산 ${won(s.netAmount)}을 확정할까요?`) && run(async () => {
    await api(`/api/admin/settlements/${s.id}/approve`, { method: 'POST', token });
    list.reload();
    notify('정산을 확정했습니다.');
  });

  return (
    <>
      <section>
        <h2>정산 실행</h2>
        <form className="inline" onSubmit={daily}>
          <label>정산 날짜<input name="date" type="date" defaultValue={yesterday} max={yesterday} required /></label>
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
                {s.status === 'PENDING' && <button onClick={() => approve(s)}>확정</button>}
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

export function AdminReturns({ token, run, fail, notify }) {
  const list = usePage('/api/admin/returns', { token, fail });

  const act = (path, body, done) => run(async () => {
    try {
      await api(`/api/admin/returns/${path}`, { method: 'POST', token, body });
      notify(done);
    } finally {
      list.reload();
    }
  });
  const refund = (id) => {
    if (window.confirm('이 신청을 환불할까요? 되돌릴 수 없습니다.')) act(`${id}/refund`, undefined, '환불했습니다.');
  };
  const reject = (e, id) => {
    e.preventDefault();
    const body = Object.fromEntries(new FormData(e.target));
    if (window.confirm('이 신청을 거절할까요?')) act(`${id}/reject`, body, '신청을 거절했습니다.');
  };

  return (
    <section>
      <h2>정지 판매자 반품</h2>
      <p className="note">정지된 판매자가 처리할 수 없는 반품·교환 신청입니다. 교환은 환불로 처리합니다.</p>
      {list.rows?.length === 0 && <p className="empty">처리할 신청이 없습니다.</p>}
      <ul className="posts">
        {list.rows?.map((r) => (
          <li key={r.id}>
            <p className="note">주문 {r.orderId}번 · {dateTime(r.requestedAt)} · {RETURN_TYPE[r.type]} 신청</p>
            <p>{r.productName} {r.quantity}개 · {won(r.amount)}</p>
            <p>{RETURN_REASON[r.reason]}: {r.detail}</p>
            {r.returnFee > 0 && <p className="note">반품 배송비 {won(r.returnFee)}을 빼고 환불합니다.</p>}
            <button className="primary" onClick={() => refund(r.id)}>환불</button>
            <form className="inline" onSubmit={(e) => reject(e, r.id)}>
              <input name="reply" maxLength={500} placeholder="거절 사유" aria-label="거절 사유" required />
              <button>거절</button>
            </form>
          </li>
        ))}
      </ul>
      <Pager {...list} />
    </section>
  );
}

const MISMATCH_TYPE = { NOT_FOUND: 'PortOne에 없음', STATUS: '결제 상태 다름', AMOUNT: '결제 금액 다름', CANCELLED: '취소 금액 다름' };

export function AdminReconciliation({ token, run, fail, notify }) {
  const [rows, setRows] = useState(null);
  const [result, setResult] = useState(null);
  const [busy, setBusy] = useState(false);
  const load = () => api('/api/admin/reconciliation', { token }).then(setRows).catch(fail);
  useEffect(() => { load(); }, [token]);

  const reconcile = () => run(async () => {
    setBusy(true);
    try {
      setResult(await api('/api/admin/reconciliation/run', { method: 'POST', token }));
      await load();
    } finally {
      setBusy(false);
    }
  });

  const resolve = (m) => {
    const memo = window.prompt('확인한 내용을 적어 주세요. 확인 완료하면 이 결제가 든 정산을 확정할 수 있습니다.')?.trim();
    if (!memo) return;
    run(async () => {
      await api(`/api/admin/reconciliation/${m.id}/resolve`, { method: 'POST', token, body: { memo } });
      await load();
      notify('확인 완료로 처리했습니다.');
    });
  };

  const reflect = (m) => {
    if (!window.confirm('PortOne에서 전액 취소된 결제입니다. 남은 상품을 모두 환불 처리하고 발송 전 상품의 재고를 되돌립니다. 반영할까요?')) return;
    run(async () => {
      await api(`/api/admin/reconciliation/${m.id}/reflect`, { method: 'POST', token });
      await load();
      notify('PG 취소를 DB에 반영했습니다.');
    });
  };

  return (
    <section>
      <h2>PG 대사</h2>
      <p className="note">최근 7일의 결제·환불을 PortOne 기록과 맞춰 봅니다. 매일 00:30에 자동으로 실행됩니다.</p>
      <button className="primary" disabled={busy} onClick={reconcile}>{busy ? '확인 중' : '지금 대사'}</button>
      {result && <p>확인 {result.checked}건 · 불일치 {result.mismatched}건 · 확인 실패 {result.failed}건</p>}
      <Table head={['발견', '주문번호', '내용', 'DB', 'PortOne', '상태', '']} rows={rows} empty="불일치가 없습니다.">
        {(m) => (
          <tr key={m.id}>
            <td>{dateTime(m.foundAt)}</td>
            <td><a href={`#admin-orders/${m.orderId}`}><u>{m.orderId}</u></a></td>
            <td>{MISMATCH_TYPE[m.type]}<div className="note">{m.portonePaymentId}</div></td>
            <td className="num">{won(m.dbAmount)}</td>
            <td className="num">{m.pgAmount === null ? '-' : won(m.pgAmount)}</td>
            <td>{m.resolvedAt ? <>닫힘<div className="note">{m.memo}</div></> : '확인 필요'}</td>
            <td className="actions">{!m.resolvedAt && m.type === 'CANCELLED' && <button onClick={() => reflect(m)}>DB에 반영</button>}
              {!m.resolvedAt && <button onClick={() => resolve(m)}>확인 완료</button>}</td>
          </tr>
        )}
      </Table>
    </section>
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
