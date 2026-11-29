import { useEffect, useState } from 'react';
import * as PortOne from '@portone/browser-sdk/v2';

// 상점 아이디와 채널 키는 브라우저에 노출되는 공개 값이다 (API 시크릿은 서버에만 있다)
const STORE_ID = import.meta.env.VITE_PORTONE_STORE_ID;
const CHANNEL_KEY = import.meta.env.VITE_PORTONE_CHANNEL_KEY;

const won = (n) => `${n.toLocaleString('ko-KR')}원`;

async function api(path, { method = 'GET', body, token } = {}) {
  const res = await fetch(path, {
    method,
    headers: {
      ...(body && { 'Content-Type': 'application/json' }),
      ...(token && { Authorization: `Bearer ${token}` }),
    },
    body: body && JSON.stringify(body),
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

export default function App() {
  const [token, setToken] = useState(() => sessionStorage.getItem('token'));
  const [role, setRole] = useState(null);
  const [message, setMessage] = useState('');
  const [version, setVersion] = useState(0); // 주문·상품이 바뀌면 목록을 다시 읽는다

  const login = (t) => {
    if (t) sessionStorage.setItem('token', t);
    else sessionStorage.removeItem('token');
    setToken(t);
    setRole(null);
  };

  // 실패는 화면 위에 그대로 보여준다. 토큰이 만료됐으면 로그아웃한다
  const run = async (task) => {
    setMessage('');
    try {
      await task();
    } catch (e) {
      if (e.status === 401 && token) login(null);
      setMessage(e.message);
    }
  };

  useEffect(() => {
    if (token) run(async () => setRole((await api('/api/me', { token })).role));
  }, [token]);

  const shared = { token, role, run, setMessage, version, refresh: () => setVersion((v) => v + 1) };

  return (
    <main>
      <header>
        <h1>market</h1>
        {token && (
          <span>
            {role === 'SELLER' ? '판매자' : role === 'BUYER' ? '구매자' : role}
            <button onClick={() => login(null)}>로그아웃</button>
          </span>
        )}
      </header>
      {message && <p className="message" role="status">{message}</p>}
      {!token && <AuthForm run={run} login={login} />}
      {role === 'SELLER' && <Seller {...shared} />}
      <Products {...shared} />
      {role === 'BUYER' && <MyOrders {...shared} />}
    </main>
  );
}

function AuthForm({ run, login }) {
  const [signup, setSignup] = useState(false);
  const [role, setRole] = useState('BUYER');

  const submit = (e) => {
    e.preventDefault();
    const f = Object.fromEntries(new FormData(e.target));
    run(async () => {
      if (signup) await api('/api/auth/signup', { method: 'POST', body: { ...f, storeName: f.storeName || null } });
      const res = await api('/api/auth/login', { method: 'POST', body: { email: f.email, password: f.password } });
      login(res.accessToken);
    });
  };

  return (
    <section>
      <h2>{signup ? '가입' : '로그인'}</h2>
      <p className="hint">연습용 서비스입니다. 실제로 쓰는 비밀번호는 넣지 마세요.</p>
      <form onSubmit={submit}>
        <label>이메일<input name="email" type="email" required /></label>
        <label>비밀번호<input name="password" type="password" minLength={8} required /></label>
        {signup && (
          <>
            <label>이름<input name="name" maxLength={50} required /></label>
            <label>
              유형
              <select name="role" value={role} onChange={(e) => setRole(e.target.value)}>
                <option value="BUYER">구매자</option>
                <option value="SELLER">판매자</option>
              </select>
            </label>
            {role === 'SELLER' && <label>가게 이름<input name="storeName" maxLength={100} required /></label>}
          </>
        )}
        <button>{signup ? '가입하고 로그인' : '로그인'}</button>
        <button type="button" className="link" onClick={() => setSignup(!signup)}>
          {signup ? '로그인으로' : '처음이면 가입'}
        </button>
      </form>
    </section>
  );
}

function Products({ token, role, run, setMessage, version, refresh }) {
  const [products, setProducts] = useState([]);
  const [selected, setSelected] = useState(null);

  useEffect(() => {
    run(async () => setProducts(await api('/api/products')));
  }, [version]);

  const open = (id) => run(async () => setSelected(await api(`/api/products/${id}`)));

  const order = (e) => {
    e.preventDefault();
    const quantity = Number(new FormData(e.target).get('quantity'));
    run(async () => {
      const res = await api('/api/orders', {
        method: 'POST', token, body: { items: [{ productId: selected.id, quantity }] },
      });
      setSelected(null);
      refresh();
      setMessage(`주문 ${res.id}번을 만들었습니다 (${won(res.totalAmount)}). 아래 내 주문에서 결제하세요.`);
    });
  };

  return (
    <section>
      <h2>상품</h2>
      {products.length === 0 && <p>등록된 상품이 없습니다.</p>}
      <ul>
        {products.map((p) => (
          <li key={p.id}>
            <button className="link" onClick={() => open(p.id)}>{p.name}</button>
            <span>{won(p.price)}</span>
          </li>
        ))}
      </ul>
      {selected && (
        <article>
          <h3>{selected.name}</h3>
          <p>{won(selected.price)} · 재고 {selected.stock}개 · {selected.status === 'ON_SALE' ? '판매 중' : '품절'}</p>
          {role === 'BUYER' && selected.status === 'ON_SALE' && (
            <form onSubmit={order}>
              <label>수량<input name="quantity" type="number" min={1} defaultValue={1} required /></label>
              <button>주문</button>
            </form>
          )}
          {!role && <p className="hint">주문하려면 구매자로 로그인하세요.</p>}
          <button className="link" onClick={() => setSelected(null)}>닫기</button>
        </article>
      )}
    </section>
  );
}

const ORDER_STATUS = { CREATED: '결제 대기', PAID: '결제 완료', CANCELED: '취소' };

function MyOrders({ token, run, setMessage, version, refresh }) {
  const [orders, setOrders] = useState([]);
  const [paying, setPaying] = useState(false);

  useEffect(() => {
    run(async () => setOrders(await api('/api/orders', { token })));
  }, [version, token]);

  const pay = (o) => run(async () => {
    setPaying(true);
    try {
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
      setMessage(`주문 ${o.id}번 결제가 완료되었습니다.`);
    } finally {
      setPaying(false);
      refresh();
    }
  });

  return (
    <section>
      <h2>내 주문</h2>
      {orders.length === 0 && <p>주문이 없습니다.</p>}
      <ul>
        {orders.map((o) => (
          <li key={o.id}>
            <span>
              {o.id}번 · {o.items.map((i) => `${i.productName} ${i.quantity}개`).join(', ')} · {won(o.totalAmount)}
            </span>
            <span>
              {ORDER_STATUS[o.status] ?? o.status}
              {o.status === 'CREATED' && STORE_ID && CHANNEL_KEY && (
                <button disabled={paying} onClick={() => pay(o)}>결제</button>
              )}
            </span>
          </li>
        ))}
      </ul>
      <p className="hint">결제하지 않은 주문은 잠시 뒤 자동으로 취소됩니다. 결제는 테스트 모드입니다.</p>
    </section>
  );
}

function Seller({ token, run, setMessage, refresh }) {
  const [settlements, setSettlements] = useState([]);

  useEffect(() => {
    run(async () => setSettlements(await api('/api/seller/settlements', { token })));
  }, [token]);

  const create = (e) => {
    e.preventDefault();
    const form = e.target;
    const f = Object.fromEntries(new FormData(form));
    run(async () => {
      await api('/api/products', {
        method: 'POST', token, body: { name: f.name, price: Number(f.price), stock: Number(f.stock), flashSale: false },
      });
      form.reset();
      refresh();
      setMessage('상품을 등록했습니다.');
    });
  };

  return (
    <>
      <section>
        <h2>상품 등록</h2>
        <form onSubmit={create}>
          <label>이름<input name="name" maxLength={200} required /></label>
          <label>가격(원)<input name="price" type="number" min={0} required /></label>
          <label>재고<input name="stock" type="number" min={0} required /></label>
          <button>등록</button>
        </form>
      </section>
      <section>
        <h2>정산</h2>
        {settlements.length === 0 && <p>아직 정산이 없습니다. 결제된 매출은 다음 날 01:00에 정산됩니다.</p>}
        {settlements.length > 0 && (
          <div className="scroll">
            <table>
              <thead>
                <tr><th>날짜</th><th>매출</th><th>환불</th><th>수수료</th><th>정산액</th></tr>
              </thead>
              <tbody>
                {settlements.map((s) => (
                  <tr key={s.id}>
                    <td>{s.settleDate}</td>
                    <td>{won(s.grossSales)}</td>
                    <td>{won(s.refundAmount)}</td>
                    <td>{won(s.feeAmount)}</td>
                    <td>{won(s.netAmount)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </section>
    </>
  );
}
