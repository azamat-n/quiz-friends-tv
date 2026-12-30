const el = id => document.getElementById(id);
const slides = [
  ['question','Вопрос на ТВ','У каждого вопроса четыре варианта ответа. Полоса над вопросом показывает, сколько времени осталось.'],
  ['answer','Разбор ответов','Когда все ответят или время закончится, на ТВ появятся правильный вариант и распределение голосов.'],
  ['scores','Таблица очков','После каждого вопроса видно, кто вышел вперёд и сколько очков набрал каждый участник.'],
  ['final','Финальный подиум','После 20 вопросов на телевизоре появится общий рейтинг. На телефоне каждый увидит своё место и очки.']
];
let slide=0;
function move(direction){
  slide=(slide+direction+slides.length)%slides.length;
  const [file,name,description]=slides[slide];
  el('slide').src='media/'+file+'.png';
  el('slide').alt=name;
  el('count').textContent='0'+(slide+1)+' / 04';
  el('caption').textContent=name;
  el('description').textContent=description;
}
el('prev').onclick=()=>move(-1);
el('next').onclick=()=>move(1);

const modal=el('game');
const topics=new Map();
for (const item of bank) {
  if (!topics.has(item[0])) topics.set(item[0],[]);
  topics.get(item[0]).push(item);
}
const symbols=['▲ А','◆ Б','● В','■ Г'];
const limit=25000;
let batch,index,total,deadline,ticker,active;
function sample(list,n){
  const pool=Array.from(list);
  return Array.from({length:n},()=>pool.splice(Math.floor(Math.random()*pool.length),1)[0]);
}
function start(){
  batch=sample(topics.values(),5).map(list=>sample(list,1)[0]);
  index=0;
  total=0;
  if (!modal.open) modal.showModal();
  draw();
}
function score(){
  el('points').textContent=total.toLocaleString('ru-RU')+' / 5 000';
}
function draw(){
  const [topic,text,options]=batch[index];
  el('position').textContent='Вопрос '+(index+1)+' / 5';
  score();
  el('category').textContent=topic;
  el('question').textContent=text;
  el('feedback').textContent='Выберите вариант ответа';
  el('continue').hidden=true;
  el('choices').replaceChildren();
  sample([0,1,2,3],4).forEach((answer,pos)=>{
    const button=document.createElement('button');
    const icon=document.createElement('b');
    icon.textContent=symbols[pos];
    button.append(icon,options[answer]);
    button.dataset.answer=answer;
    button.onclick=()=>finish(answer);
    el('choices').append(button);
  });
  el('question').focus({preventScroll:true});
  modal.scrollTop=0;
  active=true;
  deadline=performance.now()+limit;
  ticker=setInterval(tick,80);
  tick();
}
function tick(){
  const left=Math.max(0,deadline-performance.now());
  el('time').textContent=Math.ceil(left/1000)+' с';
  el('bar').style.transform='scaleX('+left/limit+')';
  if (!left) finish(null);
}
function finish(answer){
  if (!active) return;
  active=false;
  clearInterval(ticker);
  const left=Math.max(0,deadline-performance.now());
  if (!left) answer=null;
  const [, ,options,correct]=batch[index];
  const points=answer===correct?500+Math.round(500*left/limit):0;
  total+=points;
  score();
  for (const btn of el('choices').children){
    btn.disabled=true;
    const value=Number(btn.dataset.answer);
    btn.className=value===correct?'right':value===answer?'wrong':'dim';
  }
  el('feedback').textContent=points?'Верно! +'+points:(answer===null?'Время вышло. ':'')+'Правильный ответ — '+options[correct]+'.';
  el('continue').hidden=false;
  el('continue').textContent=index===4?'Итоги →':'Дальше →';
  el('continue').focus({preventScroll:true});
  if (modal.scrollHeight>modal.clientHeight) modal.scrollTop=modal.scrollHeight;
}
el('continue').onclick=()=>{
  if (index===5) return start();
  index++;
  if (index<5) return draw();
  el('position').textContent='Итоги';
  el('category').textContent='Партия завершена';
  el('time').textContent='';
  el('bar').style.transform='scaleX('+total/5000+')';
  el('question').textContent='Ваш результат — '+total.toLocaleString('ru-RU')+' из 5 000';
  el('choices').replaceChildren();
  el('feedback').textContent='Сыграем ещё раз?';
  el('continue').textContent='Новая партия ↻';
  modal.scrollTop=0;
};
document.querySelectorAll('.launch').forEach(button=>button.onclick=start);
el('close').onclick=()=>modal.close();
modal.onclose=()=>{clearInterval(ticker);active=false};
