import { useEffect, useState } from 'react';
import { api, dateTime } from './common.jsx';

/** 상품 화면의 리뷰와 문의. */
export function Feedback({ productId, token, role, run, fail, notify }) {
  const [reviews, setReviews] = useState(null);
  const [questions, setQuestions] = useState(null);
  const loadQuestions = () => api(`/api/products/${productId}/questions`).then(setQuestions).catch(fail);

  useEffect(() => {
    api(`/api/products/${productId}/reviews`).then(setReviews).catch(fail);
    loadQuestions();
  }, [productId]);

  const ask = (e) => {
    e.preventDefault();
    const form = e.target;
    run(async () => {
      await api(`/api/products/${productId}/questions`, { method: 'POST', token, body: Object.fromEntries(new FormData(form)) });
      form.reset();
      await loadQuestions();
      notify('문의를 등록했습니다.');
    });
  };

  return (
    <>
      <h3 className="tab">리뷰 {reviews?.count > 0 && `${reviews.count}건 · 평점 ${reviews.average.toFixed(1)} / 5`}</h3>
      {reviews?.count === 0 && <p className="empty">아직 리뷰가 없습니다. 상품을 받고 수령확인하면 주문내역에서 쓸 수 있습니다.</p>}
      <ul className="posts">
        {reviews?.reviews.map((r) => (
          <li key={r.id}>
            <p className="note">평점 {r.rating} · {r.author} · {dateTime(r.createdAt)}</p>
            <p>{r.content}</p>
          </li>
        ))}
      </ul>

      <h3 className="tab">상품 문의</h3>
      {role === 'BUYER' && (
        <form className="stack post-form" onSubmit={ask}>
          <label>문의 내용 (누구나 볼 수 있으니 개인정보는 쓰지 마세요)<textarea name="content" maxLength={1000} rows={3} required /></label>
          <button>문의하기</button>
        </form>
      )}
      {questions?.length === 0 && <p className="empty">아직 문의가 없습니다.</p>}
      <ul className="posts">
        {questions?.map((q) => (
          <li key={q.id}>
            <p className="note">{q.author} · {dateTime(q.createdAt)} · {q.answer ? '답변완료' : '답변대기'}</p>
            <p>{q.content}</p>
            {q.answer && <p className="answer">판매자 답변: {q.answer}</p>}
          </li>
        ))}
      </ul>
    </>
  );
}
