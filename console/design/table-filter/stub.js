// 화면 설계안 전용: /api/* 요청을 data.js(실행 중인 콘솔에서 받은 응답)로 답한다.
(function () {
  const real = window.fetch.bind(window);
  window.fetch = (url, opts) => {
    const path = String(url).split('?')[0];
    if (!path.startsWith('/api/')) return real(url, opts);
    const body = window.SNAP[path];
    const ok = body !== undefined;
    return Promise.resolve(new Response(JSON.stringify(ok ? body : { error: 'not found' }), { status: ok ? 200 : 404, headers: { 'Content-Type': 'application/json' } }));
  };
})();
