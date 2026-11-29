import { useEffect, useState } from 'react';
import { Admin, Login, MyPage } from './Account.jsx';
import { api } from './common.jsx';
import { SellerProducts, SellerSales, Settlements } from './Seller.jsx';
import { Cart, Orders, Products } from './Shop.jsx';

// 화면 이름은 주소의 # 뒤에 둔다. 라우터 없이도 뒤로가기와 새로고침이 된다
const MENU = {
  BUYER: [['', '상품'], ['cart', '장바구니'], ['orders', '주문내역'], ['mypage', '내 정보']],
  SELLER: [['', '상품'], ['seller-products', '상품관리'], ['sales', '판매내역'], ['settlements', '정산내역'], ['mypage', '내 정보']],
  ADMIN: [['', '상품'], ['admin', '정산 관리'], ['mypage', '내 정보']],
};
const GUEST_MENU = [['', '상품'], ['login', '로그인']];

export default function App() {
  const [token, setToken] = useState(() => sessionStorage.getItem('token'));
  const [role, setRole] = useState(null);
  const [view, setView] = useState(() => location.hash.slice(1));
  const [message, setMessage] = useState(null);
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
    const onHash = () => setView(location.hash.slice(1));
    window.addEventListener('hashchange', onHash);
    return () => window.removeEventListener('hashchange', onHash);
  }, []);

  useEffect(() => {
    if (token) api('/api/me', { token }).then((me) => setRole(me.role)).catch(fail);
  }, [token]);

  const addToCart = (product, quantity) => setCart((items) => {
    const found = items.find((i) => i.id === product.id);
    return found
      ? items.map((i) => (i === found ? { ...i, quantity: i.quantity + quantity } : i))
      : [...items, { id: product.id, name: product.name, price: product.price, quantity }];
  });

  const menu = token ? MENU[role] ?? [] : GUEST_MENU;
  const current = menu.some(([key]) => key === view) ? view : ''; // 권한 없는 화면은 상품 목록으로
  const shared = { token, role, run, fail, notify, login };

  const screen = {
    '': <Products {...shared} addToCart={addToCart} />,
    login: <Login {...shared} />,
    cart: <Cart {...shared} cart={cart} setCart={setCart} />,
    orders: <Orders {...shared} />,
    'seller-products': <SellerProducts {...shared} />,
    sales: <SellerSales {...shared} />,
    settlements: <Settlements {...shared} />,
    admin: <Admin {...shared} />,
    mypage: <MyPage {...shared} />,
  }[current];

  return (
    <>
      <header>
        <div className="wrap">
          <a className="logo" href="#">market</a>
          <nav>
            {menu.map(([key, label]) => (
              <a key={key} href={`#${key}`} aria-current={current === key ? 'page' : undefined} onClick={() => setMessage(null)}>
                {label}{key === 'cart' && cart.length > 0 && ` (${cart.length})`}
              </a>
            ))}
            {token && <button className="link" onClick={() => { login(null); setMessage(null); location.hash = ''; }}>로그아웃</button>}
          </nav>
        </div>
      </header>
      <main className="wrap">
        {message && <p className={message.error ? 'message error' : 'message'} role="status">{message.text}</p>}
        {screen}
      </main>
    </>
  );
}
