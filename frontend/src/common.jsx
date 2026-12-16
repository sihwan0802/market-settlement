import { useEffect, useState } from 'react';

export const PAGE_SIZE = 20;

export const won = (n) => `${n.toLocaleString('ko-KR')}원`;
export const dateTime = (s) => new Date(s).toLocaleString('ko-KR', { dateStyle: 'short', timeStyle: 'short' });

export const ORDER_STATUS = {
  CREATED: '결제대기',
  PAID: '결제완료',
  CANCELED: '주문취소',
  PARTIAL_REFUNDED: '부분환불',
  REFUNDED: '환불완료',
};
export const PRODUCT_STATUS = { ON_SALE: '판매중', SOLD_OUT: '품절', HIDDEN: '숨김' };
export const SETTLEMENT_STATUS = { PENDING: '확정 대기', APPROVED: '확정', PAID: '지급완료' };
export const shippingText = (p) => !p.shippingFee ? '무료'
  : `${won(p.shippingFee)}${p.freeShippingOver ? ` (${won(p.freeShippingOver)} 이상 무료)` : ''}`;
export const RETURN_TYPE = { RETURN: '반품', EXCHANGE: '교환' };
export const RETURN_REASON = { CHANGE_OF_MIND: '단순변심', DEFECT: '상품 불량', WRONG_ITEM: '오배송' };
export const RETURN_STATUS = { REQUESTED: '요청중', COMPLETED: '완료', REJECTED: '거절', CANCELED: '취소' };
export const POINT_TYPE = { EARN: '적립', USE: '사용', RESTORE: '환원', REVOKE: '회수' };
export const couponText = (c) => `${c.discountType === 'FIXED' ? `${won(c.value)} 할인` : `${c.value}% 할인${c.maxDiscount ? ` (최대 ${won(c.maxDiscount)})` : ''}`}${c.minOrderAmount ? ` · ${won(c.minOrderAmount)} 이상 주문` : ''}`;
export const CATEGORY = { FASHION: '패션', BEAUTY: '뷰티', FOOD: '식품', LIVING: '생활', DIGITAL: '디지털', HOBBY: '취미', ETC: '기타' };
export const DELIVERY_STATUS = { READY: '배송준비', SHIPPED: '배송중', DELIVERED: '수령완료' };

export async function api(path, { method = 'GET', body, token } = {}) {
  const json = body && !(body instanceof FormData); // 파일은 FormData 그대로 보낸다
  const res = await fetch(path, {
    method,
    headers: {
      ...(json && { 'Content-Type': 'application/json' }),
      ...(token && { Authorization: `Bearer ${token}` }),
    },
    body: json ? JSON.stringify(body) : body,
  });
  const text = await res.text();
  const data = text ? JSON.parse(text) : null;
  if (!res.ok) {
    const detail = data?.errors?.map((e) => `${e.field}: ${e.message}`).join(', ');
    const error = new Error(detail || data?.message || data?.detail || `요청 실패 (${res.status})`);
    error.status = res.status;
    throw error;
  }
  return data;
}

/** 목록 한 페이지. 안내 문구를 지우지 않고 조회한다. reload()로 같은 페이지를 다시 읽는다. */
/** cursor가 true면 쪽 번호 대신 앞 쪽의 마지막 줄(orderedAt, id)을 기준으로 다음 쪽을 읽는다 */
export function usePage(path, { token, fail, cursor = false }) {
  const [page, setPage] = useState(0);
  const [rows, setRows] = useState(null);
  const [version, setVersion] = useState(0);
  const [marks, setMarks] = useState([]); // marks[n - 1]: n쪽을 시작하는 기준

  useEffect(() => {
    let stale = false;
    const m = marks[page - 1];
    const from = !cursor ? `page=${page}` : m ? `beforeAt=${encodeURIComponent(m.orderedAt)}&beforeId=${m.id}` : `page=0`;
    api(`${path}${path.includes('?') ? '&' : '?'}${from}&size=${PAGE_SIZE}`, { token })
      .then((data) => !stale && setRows(data))
      .catch(fail);
    return () => { stale = true; };
  }, [path, page, token, version]);

  const go = (next) => {
    if (cursor && next > page && rows?.length) setMarks((m) => [...m.slice(0, page), rows[rows.length - 1]]);
    setPage(next);
  };
  return { rows, page, setPage: go, reload: () => setVersion((v) => v + 1) };
}

/** 판매자 입점 신청 항목. 가입과 재신청에서 같이 쓴다 */
export function BusinessFields({ defaults = {} }) {
  return (
    <>
      <label>가게 이름<input name="storeName" maxLength={100} defaultValue={defaults.storeName} required /></label>
      <label>사업자등록번호<input name="businessNumber" inputMode="numeric" pattern="[0-9]{3}-?[0-9]{2}-?[0-9]{5}" maxLength={12} placeholder="000-00-00000" defaultValue={defaults.businessNumber} required /></label>
      <label>대표자명<input name="representative" maxLength={50} defaultValue={defaults.representative} required /></label>
      <label>연락처<input name="phone" type="tel" pattern="[0-9\-]{9,20}" maxLength={20} defaultValue={defaults.phone} required /></label>
    </>
  );
}

export function Pager({ rows, page, setPage }) {
  const last = !rows || rows.length < PAGE_SIZE;
  if (page === 0 && last) return null;
  return (
    <div className="pager">
      <button disabled={page === 0} onClick={() => setPage(page - 1)}>이전</button>
      <span>{page + 1}</span>
      <button disabled={last} onClick={() => setPage(page + 1)}>다음</button>
    </div>
  );
}

/** 표. 아직 읽는 중이면 비워 두고, 비어 있으면 안내 한 줄만 보여준다. */
export function Table({ head, rows, empty, children }) {
  if (!rows) return null;
  if (rows.length === 0) return <p className="empty">{empty}</p>;
  return (
    <div className="scroll">
      <table>
        <thead><tr>{head.map((h) => <th key={h}>{h}</th>)}</tr></thead>
        <tbody>{rows.map(children)}</tbody>
      </table>
    </div>
  );
}
