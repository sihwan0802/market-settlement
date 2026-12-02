import { useEffect, useState } from 'react';
import { api, couponText, dateTime, Pager, POINT_TYPE, Table, usePage, won } from './common.jsx';

export function Notifications({ token, run, fail, refreshUnread }) {
  const list = usePage('/api/me/notifications', { token, fail });

  const done = () => { list.reload(); refreshUnread(); };
  const open = (n) => run(async () => {
    if (!n.read) await api(`/api/me/notifications/${n.id}/read`, { method: 'POST', token });
    refreshUnread();
    if (n.link) location.hash = n.link;
    else list.reload();
  });
  const readAll = () => run(async () => {
    await api('/api/me/notifications/read-all', { method: 'POST', token });
    done();
  });

  return (
    <section>
      <h2>알림</h2>
      <p className="note">읽은 알림은 30일 뒤에 지워집니다.</p>
      {list.rows?.length === 0 && <p className="empty">알림이 없습니다.</p>}
      {list.rows?.length > 0 && <button onClick={readAll}>모두 읽음</button>}
      <ul className="posts">
        {list.rows?.map((n) => (
          <li key={n.id} className={n.read ? 'read' : 'unread'}>
            <button className="link" onClick={() => open(n)}>{n.message}</button>
            <p className="note">{dateTime(n.createdAt)}</p>
          </li>
        ))}
      </ul>
      <Pager {...list} />
    </section>
  );
}

export function Login({ run, login }) {
  const [signup, setSignup] = useState(false);
  const [role, setRole] = useState('BUYER');

  const submit = (e) => {
    e.preventDefault();
    const f = Object.fromEntries(new FormData(e.target));
    run(async () => {
      if (signup) await api('/api/auth/signup', { method: 'POST', body: { ...f, storeName: f.storeName || null } });
      const res = await api('/api/auth/login', { method: 'POST', body: { email: f.email, password: f.password } });
      login(res.accessToken);
      location.hash = '';
    });
  };

  return (
    <section>
      <h2>{signup ? '회원가입' : '로그인'}</h2>
      <form className="stack" onSubmit={submit}>
        <label>이메일<input name="email" type="email" autoComplete="email" required /></label>
        <label>비밀번호<input name="password" type="password" minLength={8} autoComplete={signup ? 'new-password' : 'current-password'} required /></label>
        {signup && (
          <>
            <label>이름<input name="name" maxLength={50} required /></label>
            <label>
              회원 유형
              <select name="role" value={role} onChange={(e) => setRole(e.target.value)}>
                <option value="BUYER">구매자</option>
                <option value="SELLER">판매자</option>
              </select>
            </label>
            {role === 'SELLER' && <label>가게 이름<input name="storeName" maxLength={100} required /></label>}
          </>
        )}
        <button className="primary">{signup ? '가입하기' : '로그인'}</button>
      </form>
      <p><button className="link" onClick={() => setSignup(!signup)}>{signup ? '로그인' : '회원가입'}</button></p>
    </section>
  );
}

function Addresses({ token, run, fail }) {
  const [rows, setRows] = useState(null);
  const load = () => api('/api/me/addresses', { token }).then(setRows).catch(fail);
  useEffect(() => { load(); }, [token]);

  const remove = (id) => run(async () => {
    await api(`/api/me/addresses/${id}`, { method: 'DELETE', token });
    await load();
  });

  return (
    <section>
      <h2>저장한 배송지</h2>
      {rows?.length === 0 && <p className="empty">저장한 배송지가 없습니다. 주문할 때 저장할 수 있습니다.</p>}
      <Table head={['받는 사람', '연락처', '주소', '']} rows={rows?.length ? rows : null}>
        {(a) => (
          <tr key={a.id}>
            <td>{a.recipient}</td>
            <td>{a.phone}</td>
            <td>{a.address}</td>
            <td className="actions"><button onClick={() => remove(a.id)}>삭제</button></td>
          </tr>
        )}
      </Table>
    </section>
  );
}

function Benefits({ token, run, fail, notify }) {
  const [coupons, setCoupons] = useState(null);
  const [points, setPoints] = useState(null);
  const load = () => {
    api('/api/me/coupons', { token }).then(setCoupons).catch(fail);
    api('/api/me/points', { token }).then(setPoints).catch(fail);
  };
  useEffect(() => { load(); }, [token]);

  const register = (e) => {
    e.preventDefault();
    const form = e.target;
    run(async () => {
      await api('/api/me/coupons', { method: 'POST', token, body: Object.fromEntries(new FormData(form)) });
      form.reset();
      load();
      notify('쿠폰을 등록했습니다.');
    });
  };

  return (
    <>
      <section>
        <h2>쿠폰</h2>
        <form className="inline" onSubmit={register}>
          <label>쿠폰 코드<input name="code" maxLength={30} pattern="[A-Za-z0-9]{4,30}" required /></label>
          <button>등록</button>
        </form>
        {coupons?.length === 0 && <p className="empty">사용할 수 있는 쿠폰이 없습니다.</p>}
        <Table head={['쿠폰', '혜택', '만료']} rows={coupons?.length ? coupons : null}>
          {(c) => (
            <tr key={c.id}>
              <td>{c.name}</td>
              <td>{couponText(c)}</td>
              <td>{dateTime(c.expiresAt)}</td>
            </tr>
          )}
        </Table>
      </section>
      <section>
        <h2>적립금 {points && won(points.balance)}</h2>
        <p className="note">수령확인하면 낸 금액의 1%가 적립됩니다. 주문할 때 사용할 수 있습니다.</p>
        {points?.history.length === 0 && <p className="empty">적립 내역이 없습니다.</p>}
        <Table head={['일시', '구분', '금액']} rows={points?.history.length ? points.history : null}>
          {(h, n) => (
            <tr key={n}>
              <td>{dateTime(h.createdAt)}</td>
              <td>{POINT_TYPE[h.type]}</td>
              <td className="num">{h.amount > 0 && '+'}{won(h.amount)}</td>
            </tr>
          )}
        </Table>
      </section>
    </>
  );
}

export function MyPage({ token, role, run, fail, notify, login }) {
  const changePassword = (e) => {
    e.preventDefault();
    const form = e.target;
    run(async () => {
      await api('/api/me/password', { method: 'PUT', token, body: Object.fromEntries(new FormData(form)) });
      form.reset();
      notify('비밀번호를 변경했습니다.');
    });
  };

  const withdraw = (e) => {
    e.preventDefault();
    const password = new FormData(e.target).get('password');
    run(async () => {
      await api('/api/me/withdraw', { method: 'POST', token, body: { password } });
      login(null);
      location.hash = '';
      notify('탈퇴 처리되었습니다.');
    });
  };

  return (
    <>
      {role === 'BUYER' && <Benefits token={token} run={run} fail={fail} notify={notify} />}
      {role === 'BUYER' && <Addresses token={token} run={run} fail={fail} />}
      <section>
        <h2>비밀번호 변경</h2>
        <form className="stack" onSubmit={changePassword}>
          <label>현재 비밀번호<input name="currentPassword" type="password" autoComplete="current-password" required /></label>
          <label>새 비밀번호<input name="newPassword" type="password" minLength={8} autoComplete="new-password" required /></label>
          <button className="primary">변경</button>
        </form>
      </section>
      {role === 'BUYER' && (
        <section>
          <h2>회원 탈퇴</h2>
          <form className="stack" onSubmit={withdraw}>
            <label>비밀번호<input name="password" type="password" autoComplete="current-password" required /></label>
            <button>탈퇴하기</button>
          </form>
        </section>
      )}
    </>
  );
}
