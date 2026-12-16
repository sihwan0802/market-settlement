import { useEffect, useState } from 'react';
import { ForgotPassword, Linked, Login, MyPage, Notifications, OAuthDone, OAuthFailed, ResetPassword, VerifyEmail } from './Account.jsx';
import { AdminCoupons, AdminInquiries, AdminMembers, AdminNotices, AdminOrders, AdminProducts, AdminReports, AdminReconciliation, AdminRefunds, AdminReturns, AdminSellers, AdminSettlements } from './Admin.jsx';
import { api } from './common.jsx';
import { SellerProducts, SellerQuestions, SellerReturns, SellerSales, Settlements } from './Seller.jsx';
import { Inquiries, Notices } from './Support.jsx';
import { Cart, finishRedirect, Orders, ProductDetail, Products, Wishes } from './Shop.jsx';

// 화면 이름은 주소의 # 뒤에 둔다. 라우터 없이도 뒤로가기와 새로고침이 된다 (#product/3, #search/컵)
const MENU = {
  BUYER: [['', '전체 상품'], ['orders', '주문내역'], ['wishes', '찜']],
  SELLER: [['', '전체 상품'], ['seller-new', '상품등록'], ['seller-products', '상품관리'], ['sales', '판매내역'], ['returns', '반품·교환'], ['questions', '문의'], ['settlements', '정산내역']],
  ADMIN: [['', '전체 상품'], ['admin', '정산 관리'], ['admin-reconciliation', 'PG 대사'], ['admin-orders', '주문'], ['admin-refunds', '환불'], ['admin-returns', '정지 판매자 반품'], ['admin-coupons', '쿠폰'], ['admin-sellers', '입점'], ['admin-members', '회원'], ['admin-products', '상품 관리'], ['admin-reports', '신고'], ['admin-notices', '공지'], ['admin-inquiries', '문의']],
};

function parseHash() {
  const [route, ...rest] = location.hash.slice(1).split('/');
  try {
    return { route, param: decodeURIComponent(rest.join('/')) };
  } catch {
    return { route: '', param: '' };
  }
}

export default function App() {
  const [token, setToken] = useState(() => sessionStorage.getItem('token'));
  const [role, setRole] = useState(null);
  const [{ route, param }, setView] = useState(parseHash);
  const [message, setMessage] = useState(null);
  const [unread, setUnread] = useState(0);
  const [verified, setVerified] = useState(true); // 모르는 동안에는 안내를 띄우지 않는다
  const [cart, setCart] = useState(() => JSON.parse(sessionStorage.getItem('cart') ?? '[]'));

  useEffect(() => sessionStorage.setItem('cart', JSON.stringify(cart)), [cart]);

  const login = (t) => {
    if (t) sessionStorage.setItem('token', t);
    else sessionStorage.removeItem('token');
    setToken(t);
    setRole(null);
    setCart([]);
  };

  const notify = (text) => setMessage({ text });
  // 실패는 화면 위에 그대로 보여준다. 토큰이 만료됐으면 로그아웃한다
  const fail = (e) => {
    if (e.status === 401 && sessionStorage.getItem('token')) login(null);
    setMessage({ text: e.message, error: true });
  };
  const run = async (task) => {
    setMessage(null);
    try {
      await task();
    } catch (e) {
      fail(e);
    }
  };

  useEffect(() => {
    const onHash = () => {
      setView(parseHash());
      window.scrollTo(0, 0);
    };
    window.addEventListener('hashchange', onHash);
    return () => window.removeEventListener('hashchange', onHash);
  }, []);

  const refreshMe = () => token && api('/api/me', { token }).then((me) => {
    setRole(me.role);
    setVerified(me.emailVerified);
  }).catch(fail);
  useEffect(() => {
    if (token) refreshMe();
  }, [token]);

  // 안 읽은 알림 수. 화면을 옮길 때와 1분마다 다시 읽는다 (실시간 푸시는 하지 않는다)
  const refreshUnread = () => {
    if (!token) return setUnread(0);
    api('/api/me/notifications/unread-count', { token }).then((r) => setUnread(r.count)).catch(() => {});
  };
  useEffect(() => {
    refreshUnread();
    const timer = setInterval(refreshUnread, 60_000);
    return () => clearInterval(timer);
  }, [token, route]);

  // 모바일 결제는 결제 화면으로 넘어갔다가 쿼리를 달고 돌아온다
  useEffect(() => {
    const { search, pathname } = window.location;
    if (!new URLSearchParams(search).get('paymentId')) return;
    history.replaceState(null, '', pathname); // 새로고침해도 다시 처리하지 않는다
    if (token) run(() => finishRedirect({ search, token, notify, setCart }));
    else notify('로그인 후 주문내역에서 결제 상태를 확인해 주세요.');
  }, []);

  const addToCart = (product, quantity, option) => setCart((items) => {
    const found = items.find((i) => i.id === product.id && i.optionId === option?.id);
    if (found) return items.map((i) => (i === found ? { ...i, quantity: i.quantity + quantity } : i));
    return [...items, {
      id: product.id,
      optionId: option?.id,
      name: option ? `${product.name} (${option.name})` : product.name,
      price: product.price + (option?.extraPrice ?? 0),
      storeName: product.storeName,
      quantity,
    }];
  });

  const menu = token ? MENU[role] ?? [] : [['', '전체 상품']];
  const allowed = [
    ...menu.map(([key]) => key), 'product', 'search', 'store', 'category',
    ...(token ? ['mypage', 'notifications', 'linked', 'link-failed', 'inquiries'] : ['login']),
    'notices',
    'forgot', 'reset', 'verify', 'oauth', 'oauth-failed',
    ...(role === 'BUYER' ? ['cart'] : []),
  ];
  const current = allowed.includes(route) ? route : ''; // 권한 없는 화면은 상품 목록으로
  const shared = { token, role, run, fail, notify, login, refreshUnread, refreshMe };
  const clear = () => setMessage(null);

  const search = (e) => {
    e.preventDefault();
    const q = new FormData(e.target).get('q').trim();
    clear();
    location.hash = q ? `search/${encodeURIComponent(q)}` : '';
  };

  const screen = {
    '': <Products key="" {...shared} />,
    store: <Products key={`store-${param}`} seller={Number(param)} {...shared} />,
    search: <Products key={param} q={param} {...shared} />,
    category: <Products key={`category-${param}`} category={param} {...shared} />,
    product: <ProductDetail key={param} id={Number(param)} {...shared} addToCart={addToCart} />,
    login: <Login {...shared} />,
    cart: <Cart {...shared} cart={cart} setCart={setCart} />,
    orders: <Orders {...shared} />,
    wishes: <Wishes {...shared} />,
    'seller-new': <SellerProducts {...shared} register />,
    'seller-products': <SellerProducts {...shared} />,
    sales: <SellerSales {...shared} />,
    questions: <SellerQuestions {...shared} />,
    returns: <SellerReturns {...shared} />,
    settlements: <Settlements {...shared} />,
    admin: <AdminSettlements {...shared} />,
    'admin-orders': <AdminOrders key={param} orderId={param} {...shared} />,
    'admin-refunds': <AdminRefunds {...shared} />,
    'admin-returns': <AdminReturns {...shared} />,
    'admin-reconciliation': <AdminReconciliation {...shared} />,
    'admin-coupons': <AdminCoupons {...shared} />,
    'admin-sellers': <AdminSellers {...shared} />,
    'admin-members': <AdminMembers {...shared} />,
    'admin-products': <AdminProducts {...shared} />,
    'admin-reports': <AdminReports {...shared} />,
    'admin-notices': <AdminNotices {...shared} />,
    'admin-inquiries': <AdminInquiries {...shared} />,
    notices: <Notices {...shared} />,
    inquiries: <Inquiries {...shared} />,
    mypage: <MyPage {...shared} />,
    notifications: <Notifications {...shared} />,
    forgot: <ForgotPassword {...shared} />,
    // 메일 링크의 토큰은 shared의 token(로그인 토큰)에 덮이지 않게 다른 이름으로 넘긴다
    reset: <ResetPassword key={param} linkToken={param} {...shared} />,
    verify: <VerifyEmail key={param} linkToken={param} {...shared} />,
    oauth: <OAuthDone key={param} code={param} {...shared} />,
    'oauth-failed': <OAuthFailed key={param} message={param} back="login" {...shared} />,
    linked: <Linked key={param} provider={param} {...shared} />,
    'link-failed': <OAuthFailed key={`link-${param}`} message={param} back="mypage" {...shared} />,
  }[current];

  return (
    <>
      <header>
        <div className="wrap bar">
          <a className="logo" href="#" onClick={clear}>셈마켓</a>
          <nav>
            {menu.map(([key, label]) => (
              <a key={key} href={`#${key}`} aria-current={current === key ? 'page' : undefined} onClick={clear}>{label}</a>
            ))}
          </nav>
          <form className="search" onSubmit={search} role="search">
            <input key={current === 'search' ? param : ''} name="q" type="search" maxLength={100} defaultValue={current === 'search' ? param : ''} placeholder="상품 검색" aria-label="상품 검색" />
          </form>
          <div className="account">
            {token ? (
              <>
                <a href="#notifications" onClick={clear}>알림{unread > 0 && <b className="badge">{unread}</b>}</a>
                <a href="#mypage" onClick={clear}>내 정보</a>
                <button className="link" onClick={() => { api('/api/me/logout', { method: 'POST', token }).catch(() => {}); login(null); clear(); location.hash = ''; }}>로그아웃</button>
              </>
            ) : (
              <a href="#login" onClick={clear}>로그인</a>
            )}
            {(!token || role === 'BUYER') && (
              <a href={token ? '#cart' : '#login'} className="cart-link" onClick={clear}>장바구니 {cart.length}</a>
            )}
          </div>
        </div>
      </header>
      {token && !verified && (
        <p className="message" role="status">
          이메일 인증을 해야 주문할 수 있습니다. 가입한 메일의 링크를 눌러 주세요.{' '}
          <button className="link" onClick={() => run(async () => {
            await api('/api/me/email/resend', { method: 'POST', token });
            notify('인증 메일을 다시 보냈습니다. (1분에 한 번만 보낼 수 있습니다)');
          })}>메일 다시 보내기</button>
        </p>
      )}
      <main className="wrap">
        {message && <p className={message.error ? 'message error' : 'message'} role="status">{message.text}</p>}
        {screen}
      </main>
      <footer>
        <div className="wrap">
          <strong>셈마켓</strong>
          <p>작은 가게들이 모인 마켓</p>
          <p><a href="#notices" onClick={clear}>공지사항</a>{token && <> · <a href="#inquiries" onClick={clear}>문의하기</a></>}</p>
        </div>
      </footer>
    </>
  );
}
