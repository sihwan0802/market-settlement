import { useState } from 'react';
import { api } from './common.jsx';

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
      <p className="note">연습용 서비스입니다. 실제로 쓰는 비밀번호는 넣지 마세요.</p>
    </section>
  );
}

export function MyPage({ token, role, run, notify, login }) {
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

export function Admin({ token, run }) {
  const [result, setResult] = useState(null);
  const yesterday = new Date(Date.now() - 86_400_000).toLocaleDateString('sv-SE');

  const submit = (e) => {
    e.preventDefault();
    const date = new FormData(e.target).get('date');
    run(async () => setResult(await api(`/api/admin/settlements/daily?date=${date}`, { method: 'POST', token })));
  };

  return (
    <section>
      <h2>정산 실행</h2>
      <form className="inline" onSubmit={submit}>
        <label>정산 날짜<input name="date" type="date" defaultValue={yesterday} required /></label>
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
  );
}
