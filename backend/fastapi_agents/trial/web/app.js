const $ = id => document.getElementById(id);
const samples = {
  party: ["今晚线上游戏统一几点结束？", "希望大家都能参加，允许提前离开。", [["23:00 结束", "过早散场"], ["晚上十一点", ""], ["23 点结束", "通宵"], ["20 点前结束", "玩到 23 点"]]],
  rain: ["明天在长沙办读书会，室内还是户外？", "请查现在的北京时间和明天 15:00 的降水概率。", [["降水概率达到 50% 就去室内，否则去户外", ""], ["不下雨想坐在户外", "淋雨"], ["都可以", ""]]],
  book: ["下次读书会聊哪类作品？", "选一个适合新成员的主题。", [["科幻", ""], ["历史", "科幻"], ["科幻作品", ""], ["想读历史", ""]]],
  walk: ["杭州西湖从断桥残雪步行到平湖秋月，半小时够吗？", "请用高德核实步行路线和时间。", []],
  web: ["想一次从 DeepSeek Search 获取 60 条结果，如何设计？", "先搜索并阅读官网文档，核对 count 上限与 Fetch 正文格式。", []]
};
const tools = {clock:"当前时间",hourly_rain:"小时天气",weather:"高德天气",search:"地点搜索",detail:"地点详情",walk:"步行规划",geocode:"地理编码",deepseek_search:"网页搜索",deepseek_fetch:"网页抓取"};
const origins = {amap_mcp:"高德地图",open_meteo:"Open-Meteo",group:"群内意见"};
const bases = {MAJORITY:"多数意见",TIE:"人数持平",FEASIBILITY:"客观限制"};
const rounds = [];
let socket, timer, survey = true, busy = false;
function element(tag, text, cls) {
  const node = document.createElement(tag);
  if (text != null) node.textContent = text;
  if (cls) node.className = cls;
  return node;
}
function mode(questionnaire) {
  survey = questionnaire;
  $("survey").setAttribute("aria-pressed", survey);
  $("direct").setAttribute("aria-pressed", !survey);
  $("surveyArea").hidden = !survey;
}
function renumber() {
  const rows = [...$("opinions").children];
  $("count").textContent = rows.length + " 人";
  $("add").disabled = rows.length >= 200 || busy;
  rows.forEach((row,i) => {
    row.firstChild.textContent = String(i+1).padStart(2,"0");
    row.querySelectorAll("textarea").forEach((input, j) => {
      input.setAttribute("aria-label","成员 "+(i+1)+(j ? " 不想要的" : " 想要的"));
    });
    row.lastChild.setAttribute("aria-label","移除成员 "+(i+1));
    row.lastChild.disabled = rows.length === 1 || busy;
  });
}
function add(values = ["", ""]) {
  const row = element("div",null,"opinion");
  row.append(element("span"));
  for (const text of values) {
    const input = element("textarea");
    input.rows = 1;
    input.maxLength = 300;
    input.placeholder = "可留空";
    input.value = text;
    input.oninput = () => {
      input.style.height = "auto";
      input.style.height = input.scrollHeight + 2 + "px";
    };
    row.append(input);
  }
  const remove = element("button","×");
  remove.type = "button";
  remove.onclick = () => { row.remove(); renumber(); };
  row.append(remove);
  $("opinions").append(row);
  row.querySelectorAll("textarea").forEach(input => input.oninput());
  renumber();
  return row.querySelector("textarea");
}
function load([goal, prompt, opinions]) {
  $("goal").value = goal;
  $("prompt").value = prompt;
  mode(opinions.length > 0);
  $("opinions").replaceChildren();
  if (opinions.length) opinions.forEach(add);
  else add();
}
function list(items) {
  const ul = element("ul");
  items.forEach(item => ul.append(element("li", item)));
  return ul;
}
function render(index) {
  const {proposal:p, tools:counts, tokens, elapsed} = rounds[index];
  const out = $("output");
  $("round").value = index;
  $("round").hidden = false;
  $("empty").hidden = true;
  out.hidden = false;
  const action = element("div",null,"action");
  action.append(element("h3",p.title),element("p",p.action));
  out.replaceChildren(action);
  const tags = element("div",null,"tags");
  Object.entries(counts).forEach(([name,n]) => tags.append(element("span",(tools[name]||name)+" × "+n,"tag")));
  if (tags.children.length) out.append(tags);
  out.append(element("h3","决策理由"),list(p.reasons));
  if (p.conflicts.length) out.append(element("h3","分歧与取舍"));
  for (const c of p.conflicts) {
    const block = element("div",null,"conflict");
    const title = element("strong",c.issue);
    title.prepend(element("span",bases[c.basis]));
    block.append(title,element("p","采纳方向　"+c.chosen),element("p",c.reason));
    out.append(block);
  }
  if (p.warnings.length) {
    const warning = element("div",null,"warning");
    warning.append(element("h3","待确认"),list(p.warnings));
    out.append(warning);
  }
  const details = element("details");
  details.append(element("summary","依据与来源 · "+p.evidence.length+" 条　"+elapsed+" 秒 · "+tokens+" tokens"));
  for (const e of p.evidence) {
    const date = new Date(e.observed_at).toLocaleString("zh-CN",{timeZone:"Asia/Shanghai",hour12:false});
    details.append(element("p",origins[e.source]+" · "+date+" 北京时间\n"+e.fact));
  }
  if (p.evidence.some(e => e.source === "open_meteo")) {
    const source = element("a","逐小时天气数据由 Open-Meteo 提供，按北京时间筛选");
    source.href = "https://open-meteo.com/";
    source.target = "_blank";
    source.rel = "noopener noreferrer";
    details.append(source);
  }
  out.append(details);
  $("follow").hidden = Number(index) !== rounds.length-1;
}
function progress(waiting) {
  busy = waiting;
  clearInterval(timer);
  document.querySelectorAll("button,select,textarea").forEach(el => el.disabled = waiting);
  $("submit").disabled = waiting || socket?.readyState !== WebSocket.OPEN;
  renumber();
  $("loading").hidden = !waiting;
  $("empty").hidden = waiting || !!rounds.length;
  $("output").hidden = waiting || !rounds.length;
  $("follow").hidden = waiting || !rounds.length || Number($("round").value) !== rounds.length-1;
  if (waiting) {
    $("error").hidden = true;
    const start = Date.now();
    $("timer").textContent = "0 秒";
    timer = setInterval(() => $("timer").textContent = Math.floor((Date.now()-start)/1000)+" 秒", 1000);
    if (matchMedia("(max-width:820px)").matches) $("loading").scrollIntoView({behavior:"smooth"});
  }
}
function error(text) {
  progress(false);
  $("error").textContent = text;
  $("error").hidden = false;
}
function connect() {
  if (socket) { socket.onclose = null; socket.close(); }
  $("status").className = "";
  $("status").textContent = "连接中";
  $("submit").disabled = true;
  socket = new WebSocket("ws://"+location.host+"/session");
  socket.onmessage = event => {
    const data = JSON.parse(event.data);
    if (data.model) {
      $("status").textContent = data.model;
      $("status").className = "ready";
      $("submit").disabled = false;
    } else if (data.error) {
      error(data.error);
    } else {
      rounds.push(data);
      $("round").add(new Option("第 "+rounds.length+" 轮",rounds.length-1));
      $("follow").querySelector("textarea").value = "";
      progress(false);
      render(rounds.length-1);
    }
  };
  socket.onclose = () => {
    $("status").textContent = "已断开";
    $("status").className = "";
    error("本机连接已断开，请点击新讨论重连。");
    $("follow").hidden = true;
  };
}
function start(sample) {
  rounds.length = 0;
  $("round").replaceChildren();
  $("round").hidden = $("error").hidden = $("output").hidden = $("follow").hidden = true;
  $("empty").hidden = false;
  $("follow").reset();
  load(sample);
  connect();
}
function send(data) {
  if (busy || socket.readyState !== WebSocket.OPEN) return;
  progress(true);
  socket.send(JSON.stringify(data));
}
$("survey").onclick = () => mode(true);
$("direct").onclick = () => mode(false);
$("add").onclick = () => add().focus();
$("reset").onclick = () => { start(["","",[]]); $("goal").focus(); };
$("sample").onchange = event => {
  if (event.target.value) start(samples[event.target.value]);
  event.target.value = "";
};
$("round").onchange = event => render(event.target.value);
$("question").onsubmit = event => {
  event.preventDefault();
  const goal = $("goal").value.trim();
  if (!goal) return $("goal").focus();
  const opinions = survey ? [...$("opinions").children].map(row => {
    const [want, avoid] = row.querySelectorAll("textarea");
    return {want:want.value.trim(), avoid:avoid.value.trim()};
  }) : [];
  send({goal, prompt:$("prompt").value.trim(), opinions});
};
$("follow").onsubmit = event => {
  event.preventDefault();
  const prompt = event.target.querySelector("textarea").value.trim();
  if (prompt) send({goal:$("goal").value.trim(), prompt, opinions:[]});
};
start(samples.party);
