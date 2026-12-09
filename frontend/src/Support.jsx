import { dateTime, Pager, usePage, api } from './common.jsx';

export function Notices({ fail }) {
  const list = usePage('/api/notices', { fail });
  return (
    <section>
      <h2>공지사항</h2>
      {list.rows?.length === 0 && <p className="empty">공지가 없습니다.</p>}
      {list.rows?.map((n) => (
        <details key={n.id}>
          <summary>{n.title} <small>{dateTime(n.createdAt)}</small></summary>
          <p className="description">{n.body}</p>
        </details>
      ))}
      <Pager {...list} />
    </section>
  );
}

export function Inquiries({ token, run, fail, notify }) {
  const list = usePage('/api/me/inquiries', { token, fail });

  const ask = (e) => {
    e.preventDefault();
    const form = e.target;
    run(async () => {
      await api('/api/me/inquiries', { method: 'POST', token, body: Object.fromEntries(new FormData(form)) });
      form.reset();
      list.reload();
      notify('문의를 남겼습니다. 답변이 달리면 알림으로 알려드립니다.');
    });
  };

  return (
    <>
      <section>
        <h2>문의하기</h2>
        <form className="stack" onSubmit={ask}>
          <label>제목<input name="title" maxLength={100} required /></label>
          <label>내용<textarea name="body" maxLength={1000} rows={4} required /></label>
          <button className="primary">문의 남기기</button>
        </form>
      </section>
      <section>
        <h2>내 문의</h2>
        {list.rows?.length === 0 && <p className="empty">남긴 문의가 없습니다.</p>}
        {list.rows?.map((i) => (
          <details key={i.id}>
            <summary>{i.title} <small>{i.status === 'ANSWERED' ? '답변 완료' : '답변 대기'} · {dateTime(i.createdAt)}</small></summary>
            <p className="description">{i.body}</p>
            {i.answer && <p className="description"><strong>답변</strong> {i.answer}</p>}
          </details>
        ))}
        <Pager {...list} />
      </section>
    </>
  );
}
