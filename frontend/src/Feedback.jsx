import { useEffect, useState } from 'react';
import { api, dateTime } from './common.jsx';

/** 상품 화면의 리뷰와 문의. */
export function Feedback({ productId, token, role, run, fail, notify }) {
  const [reviews, setReviews] = useState(null);
  const [questions, setQuestions] = useState(null);
  const [filter, setFilter] = useState({ sort: 'LATEST', photoOnly: false });
  const loadQuestions = () => api(`/api/products/${productId}/questions`).then(setQuestions).catch(fail);

  useEffect(() => {
    let stale = false; // 빠르게 바꾸면 늦게 온 이전 결과는 버린다
    api(`/api/products/${productId}/reviews?${new URLSearchParams(filter)}`)
      .then((data) => !stale && setReviews(data))
      .catch(fail);
    return () => { stale = true; };
  }, [productId, filter]);

  useEffect(() => {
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
      {reviews?.count > 0 && (
        <div className="filters">
          <label className="check"><input type="checkbox" checked={filter.photoOnly} onChange={(e) => setFilter({ ...filter, photoOnly: e.target.checked })} />사진 리뷰만</label>
          <select value={filter.sort} aria-label="리뷰 정렬" onChange={(e) => setFilter({ ...filter, sort: e.target.value })}>
            <option value="LATEST">최신순</option>
            <option value="RATING_HIGH">평점 높은순</option>
            <option value="RATING_LOW">평점 낮은순</option>
          </select>
        </div>
      )}
      {reviews?.count > 0 && reviews.reviews.length === 0 && <p className="empty">사진 리뷰가 아직 없습니다.</p>}
      <ul className="posts">
        {reviews?.reviews.map((r) => (
          <li key={r.id}>
            <p className="note">평점 {r.rating} · {r.author} · {dateTime(r.createdAt)}</p>
            <p>{r.content}</p>
            {r.photoIds && (
              <div className="thumbs">
                {r.photoIds.split(',').map((id, n) => (
                  <a key={id} href={`/api/review-images/${id}`} target="_blank" rel="noreferrer">
                    <img src={`/api/review-images/${id}`} alt={`${r.author} 리뷰 사진 ${n + 1}`} loading="lazy" />
                  </a>
                ))}
              </div>
            )}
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
