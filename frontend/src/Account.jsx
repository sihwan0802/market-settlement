import { useEffect, useRef, useState } from 'react';
import { api, BusinessFields, couponText, dateTime, Pager, POINT_TYPE, Table, usePage, won } from './common.jsx';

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

export function ForgotPassword({ run, notify }) {
  const submit = (e) => {
    e.preventDefault();
    const email = new FormData(e.target).get('email');
    run(async () => {
      await api('/api/auth/password/forgot', { method: 'POST', body: { email } });
      notify('가입된 이메일이면 재설정 링크를 보냈습니다. 30분 안에 사용해 주세요.');
    });
  };
  return (
    <section>
      <h2>비밀번호 찾기</h2>
      <form className="stack" onSubmit={submit}>
        <label>가입한 이메일<input name="email" type="email" autoComplete="email" required /></label>
        <button className="primary">재설정 링크 받기</button>
      </form>
    </section>
  );
}

export function ResetPassword({ linkToken, run, notify }) {
  const submit = (e) => {
    e.preventDefault();
    const data = new FormData(e.target);
    const newPassword = data.get('newPassword');
    run(async () => {
      if (newPassword !== data.get('confirm')) throw new Error('새 비밀번호가 서로 다릅니다.');
      await api('/api/auth/password/reset', { method: 'POST', body: { token: linkToken, newPassword } });
      notify('비밀번호를 바꿨습니다. 새 비밀번호로 로그인해 주세요.');
      location.hash = 'login';
    });
  };
  return (
    <section>
      <h2>새 비밀번호</h2>
      <form className="stack" onSubmit={submit}>
        <label>새 비밀번호 (8자 이상)<input name="newPassword" type="password" minLength={8} maxLength={72} autoComplete="new-password" required /></label>
        <label>새 비밀번호 확인<input name="confirm" type="password" minLength={8} maxLength={72} autoComplete="new-password" required /></label>
        <button className="primary">변경</button>
      </form>
    </section>
  );
}

export function VerifyEmail({ linkToken, run, notify, refreshMe }) {
  const [done, setDone] = useState(false);
  const started = useRef(false); // 개발 모드는 효과를 두 번 돌려서, 일회용 링크가 두 번째에 실패로 보인다
  // 메일의 링크를 열면 바로 인증한다
  useEffect(() => {
    if (started.current) return;
    started.current = true;
    run(async () => {
      await api('/api/auth/email/verify', { method: 'POST', body: { token: linkToken } });
      setDone(true);
      notify('이메일 인증이 끝났습니다.');
      refreshMe();
    });
  }, [linkToken]);
  return (
    <section>
      <h2>이메일 인증</h2>
      <p>{done ? '인증이 끝났습니다. 이제 주문할 수 있습니다.' : '인증하는 중입니다...'}</p>
    </section>
  );
}

const SOCIAL = { KAKAO: '카카오로 로그인', GOOGLE: 'Google로 로그인' };

// 소셜 로그인이 끝나 돌아온 화면. 주소의 일회용 코드를 토큰으로 바꾼다
export function OAuthDone({ code, run, login }) {
  const started = useRef(false); // 개발 모드는 효과를 두 번 돌려서, 일회용 코드가 두 번째에 실패로 보인다
  useEffect(() => {
    if (started.current) return;
    started.current = true;
    run(async () => {
      const res = await api('/api/auth/oauth/exchange', { method: 'POST', body: { token: code } });
      login(res.accessToken);
      location.hash = '';
    });
  }, [code]);
  return <section><h2>로그인</h2><p>로그인하는 중입니다...</p></section>;
}

export function OAuthFailed({ message, back, fail }) {
  const shown = useRef(false);
  useEffect(() => {
    if (shown.current) return;
    shown.current = true;
    fail(new Error(message));
    location.hash = back;
  }, []);
  return null;
}

const PROVIDER_NAME = { KAKAO: '카카오', GOOGLE: 'Google' };

// 계정 연결을 마치고 돌아온 화면
export function Linked({ provider, notify }) {
  const shown = useRef(false);
  useEffect(() => {
    if (shown.current) return;
    shown.current = true;
    notify(`${PROVIDER_NAME[provider] ?? ''} 계정을 연결했습니다.`);
    location.hash = 'mypage';
  }, []);
  return null;
}

function SocialLinks({ token, run, fail, me }) {
  const [providers, setProviders] = useState([]);
  useEffect(() => {
    api('/api/auth/oauth/providers').then(setProviders).catch(fail);
  }, []);

  const link = (e) => {
    e.preventDefault();
    const provider = e.nativeEvent.submitter.value;
    const password = new FormData(e.target).get('password');
    run(async () => {
      const res = await api(`/api/me/oauth/${provider.toLowerCase()}/link`, { method: 'POST', token, body: { password } });
      location.href = res.url;
    });
  };

  if (providers.length === 0) return null;
  const rest = providers.filter((p) => !me.linked.includes(p));
  return (
    <section>
      <h2>소셜 계정 연결</h2>
      {me.linked.length > 0 && <p className="note">연결됨: {me.linked.map((p) => PROVIDER_NAME[p]).join(', ')}</p>}
      {rest.length > 0 && (
        <form className="stack" onSubmit={link}>
          <p className="note">연결하면 다음부터 그 계정으로도 로그인할 수 있습니다.</p>
          {me.hasPassword && <label>현재 비밀번호<input name="password" type="password" autoComplete="current-password" required /></label>}
          {rest.map((p) => <button key={p} value={p}>{PROVIDER_NAME[p]} 연결</button>)}
        </form>
      )}
    </section>
  );
}

export function Login({ run, login }) {
  const [signup, setSignup] = useState(false);
  const [providers, setProviders] = useState([]);
  useEffect(() => {
    api('/api/auth/oauth/providers').then(setProviders).catch(() => {});
  }, []);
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
      {!signup && <p className="note"><a href="#forgot">비밀번호를 잊으셨나요?</a></p>}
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
            {role === 'SELLER' && (
              <>
                <BusinessFields />
                <p className="note">관리자가 승인한 뒤에 상품을 등록할 수 있습니다.</p>
              </>
            )}
          </>
        )}
        <button className="primary">{signup ? '가입하기' : '로그인'}</button>
      </form>
      {!signup && providers.length > 0 && (
        <div className="stack social">
          {providers.map((p) => (
            <a key={p} className={`button social-${p.toLowerCase()}`} href={`/api/auth/oauth/${p.toLowerCase()}/login`}>{SOCIAL[p]}</a>
          ))}
        </div>
      )}
      <p><button className="link" onClick={() => setSignup(!signup)}>{signup ? '로그인' : '회원가입'}</button></p>
    </section>
  );
}

function Addresses({ token, run, fail }) {
  const [rows, setRows] = useState(null);
  const load = () => api('/api/me/addresses', { token }).then(setRows).catch(fail);
  useEffect(() => { load(); }, [token]);

  const remove = (id) => window.confirm('이 배송지를 삭제할까요?') && run(async () => {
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
  const [me, setMe] = useState(null);
  useEffect(() => {
    api('/api/me', { token }).then(setMe).catch(fail);
  }, [token]);
  const hasPassword = me?.hasPassword ?? null; // 소셜 가입 계정은 비밀번호가 없다

  const changePassword = (e) => {
    e.preventDefault();
    const form = e.target;
    const { confirm, ...body } = Object.fromEntries(new FormData(form));
    run(async () => {
      if (body.newPassword !== confirm) throw new Error('새 비밀번호가 서로 다릅니다.');
      await api('/api/me/password', { method: 'PUT', token, body });
      form.reset();
      notify('비밀번호를 변경했습니다.');
    });
  };

  const withdraw = (e) => {
    e.preventDefault();
    const password = new FormData(e.target).get('password');
    if (!window.confirm('정말 탈퇴할까요? 탈퇴하면 되돌릴 수 없습니다.')) return;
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
      {hasPassword && (
        <section>
          <h2>비밀번호 변경</h2>
          <form className="stack" onSubmit={changePassword}>
            <label>현재 비밀번호<input name="currentPassword" type="password" autoComplete="current-password" required /></label>
            <label>새 비밀번호<input name="newPassword" type="password" minLength={8} autoComplete="new-password" required /></label>
            <label>새 비밀번호 확인<input name="confirm" type="password" minLength={8} autoComplete="new-password" required /></label>
            <button className="primary">변경</button>
          </form>
        </section>
      )}
      {me && <SocialLinks token={token} run={run} fail={fail} me={me} />}
      {(role === 'BUYER' || role === 'SELLER') && hasPassword !== null && (
        <section>
          <h2>회원 탈퇴</h2>
          <form className="stack" onSubmit={withdraw}>
            <p className="note">{role === 'SELLER'
              ? '탈퇴하면 되돌릴 수 없고, 상품이 모두 숨겨집니다. 진행 중인 주문, 수령 후 7일 이내 주문, 확정 전 정산이 있으면 탈퇴할 수 없습니다.'
              : '탈퇴하면 되돌릴 수 없고, 배송지와 찜 목록이 삭제됩니다.'}</p>
            {hasPassword
              ? <label>비밀번호<input name="password" type="password" autoComplete="current-password" required /></label>
              : <label><input name="agree" type="checkbox" required /> 위 내용을 확인했고 탈퇴합니다</label>}
            <button>탈퇴하기</button>
          </form>
        </section>
      )}
    </>
  );
}
