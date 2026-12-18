
(function(){
  var q=document.getElementById('q'),h=document.getElementById('hits');
  function run(){
    var t=q.value.trim().toLowerCase();
    if(!t){h.style.display='none';return}
    var r=(window.SEARCH_INDEX||[]).map(function(e){
      var n=e.n.toLowerCase(),s=0;
      if(n===t)s=100;else if(n.indexOf(t)===0)s=60;else if(n.indexOf(t)>=0)s=40;else if((e.d||'').toLowerCase().indexOf(t)>=0)s=10;
      return [s,e]}).filter(function(x){return x[0]>0}).sort(function(a,b){return b[0]-a[0]}).slice(0,25);
    h.innerHTML=r.length?r.map(function(x){var e=x[1];return '<a href="'+e.p+'">'+e.n.replace(/</g,'&lt;')+' <em style="opacity:.6">· '+e.k+'</em><span>'+(e.d||'').replace(/</g,'&lt;')+'</span></a>'}).join(''):'<a>No results</a>';
    h.style.display='block'}
  var tb=document.getElementById('theme');
  function paint(){var t=document.documentElement.dataset.theme;tb.textContent='Theme: '+(t==='flat'?'One Color':'Minecraft')}
  tb.addEventListener('click',function(){var n=document.documentElement.dataset.theme==='flat'?'mc':'flat';document.documentElement.dataset.theme=n;try{localStorage.setItem('rq-theme',n)}catch(e){}paint()});
  paint();
  q.addEventListener('input',run);
  q.addEventListener('focus',run);
  document.addEventListener('click',function(e){if(e.target!==q&&!h.contains(e.target))h.style.display='none'});
  document.addEventListener('keydown',function(e){if(e.key==='/'&&document.activeElement!==q){e.preventDefault();q.focus()}if(e.key==='Escape'){h.style.display='none';q.blur()}});
})();
