<script setup>
import { computed, reactive, ref, watch, onMounted, onUnmounted } from 'vue'
import SceneCard from './components/SceneCard.vue'
import ChipGroup from './components/ChipGroup.vue'
import CandidateCard from './components/CandidateCard.vue'
import MapPreview from './components/MapPreview.vue'
import AuthView from './components/AuthView.vue'
import brandLogo from './assets/brand-logo.svg'
import QrShareDialog from './components/QrShareDialog.vue'
import ScanRoom from './components/ScanRoom.vue'
import NavIcon from './components/NavIcon.vue'
import { getCurrentUser, logout, liveMode } from './services/authGateway'

const user=ref(getCurrentUser())
const storageKey=()=>`zenmeshuo.vue.state.${user.value?.id || 'guest'}.v2`
const defaults={
  scene:'food',sceneSelected:true,submitted:false,vetoed:false,selectedCandidate:'',roomId:'',
  roomName:'周五下班去哪里',city:'',plannedTime:'',deadline:'',
  food:{wants:['日料','意大利菜'],avoids:['太辣'],budget:'¥ 120 / 人',travel:'步行 20 分钟',origin:'静安寺 · 上海',queue:['最多 15 分钟']},
  outing:{interests:['展览艺术','城市探索'],needs:['室内优先','低体力'],budget:'¥ 180 / 人',travel:'地铁 45 分钟',period:'周六 13:00 — 18:00',origin:'徐家汇 · 上海'},
  voteOrder:[]
}
function readState(){try{return JSON.parse(localStorage.getItem(storageKey())||'{}')}catch{return {}}}
let saved=readState()
const state=reactive({...defaults,...saved,food:{...defaults.food,...saved.food},outing:{...defaults.outing,...saved.outing}})
const initialParams=new URLSearchParams(location.search)
const requestedScreen=initialParams.get('screen')||'home'
const protectedScreens=new Set(['create','join','scan','food','outing','waiting','candidates','out_candidates','vote','veto','result','out_result','empty'])
const pendingTarget=ref(!user.value&&protectedScreens.has(requestedScreen)?requestedScreen:'home')
const pendingScene=ref('')
const pendingInvite=ref(initialParams.has('room')?{room:initialParams.get('room'),name:initialParams.get('name'),scene:initialParams.get('scene')}:null)
const screen=ref(!user.value&&protectedScreens.has(requestedScreen)?'login':requestedScreen)
const shareOpen=ref(false)
const roomsKey='zenmeshuo.demo.rooms.v1'
function readRooms(){try{return JSON.parse(localStorage.getItem(roomsKey)||'{}')}catch{return {}}}
const rooms=ref(readRooms())
const currentRoom=computed(()=>rooms.value[state.roomId]||null)
const members=computed(()=>currentRoom.value?.members||[])
const submittedCount=computed(()=>members.value.filter(member=>member.submitted).length)
const selfSubmitted=computed(()=>members.value.find(member=>member.id===user.value?.id)?.submitted||false)
function saveRooms(){localStorage.setItem(roomsKey,JSON.stringify(rooms.value))}
function ensureRoom(id,name,scene){const all={...rooms.value};const room=all[id]||{id,name,scene,members:[]};if(user.value&&!room.members.some(member=>member.id===user.value.id))room.members.push({id:user.value.id,submitted:false});all[id]=room;rooms.value=all;saveRooms()}
function markSubmitted(){const room=currentRoom.value;if(!room||!user.value)return;const member=room.members.find(item=>item.id===user.value.id);if(member)member.submitted=true;rooms.value={...rooms.value,[room.id]:room};saveRooms()}
function syncRooms(event){if(event.key===roomsKey)rooms.value=readRooms()}
const shareUrl=computed(()=>{const url=new URL(import.meta.env.VITE_PUBLIC_JOIN_ORIGIN||location.href,location.origin);url.search=new URLSearchParams({screen:'join',room:state.roomId||'F7K2',name:state.roomName,scene:state.scene}).toString();return url.href})
watch(state,()=>{if(user.value)localStorage.setItem(storageKey(),JSON.stringify(state))},{deep:true})
const pages={home:['GROUP DECISIONS, MADE HUMAN','', '吃什么、去哪玩、做什么。让每个人匿名说出真实偏好，轻松找到大家都愿意去的答案。'],create:['START A ROOM / 01','发起一次，一起决定。','先选择今天要讨论的事。房间创建后，可以把链接发给朋友。'],join:['YOU ARE INVITED / #F7K2','朋友们，等你来说。','这是一次匿名决策。加入房间后，你可以放心填写真实偏好。'],food:['PREFERENCES / FOOD','吃什么，按你的心意来。','你的答案仅用于匹配，不会向其他参与者公开。先说不能妥协的，再说喜欢的。'],outing:['PREFERENCES / OUTING','这次出去玩，你想怎么过？','“去哪玩”会选择一个地点或活动。说说你的时间、预算和体力边界。'],waiting:['ROOM #F7K2 / LIVE','大家正在说。','已邀请 4 位朋友，收到匿名偏好。截止后会进入候选筛选。'],candidates:['SHORTLIST / 03 OPTIONS','我们找到了 3 个不错的选择。','这些候选先通过已知硬约束检查，再按群体满意度排序。缺失信息会单独标记。'],out_candidates:['OUTING SHORTLIST / 03 OPTIONS','周末，选一个好去处。','这 3 个地点都符合已知时间与预算边界。天气、余票和预约情况请在出发前确认。'],vote:['PRIVATE BALLOT / 02','把你愿意去的，排个顺序。','投票对其他人匿名。拖动候选调整顺序；不愿意去的，可以留在下方。'],veto:['ONE LAST SAY / 03','还有一次，说“不”的机会。','暂定结果已经产生。若你确实不想去，可以匿名行使一次无理由否决权。'],result:['DECISION MADE / #F7K2','就这么说定了。','本轮决策已结束。每个人的已知硬约束均通过检查，以下信息仍需出发前确认。'],out_result:['OUTING DECISION / #F7K2','周末，就去这里。','本轮出游决策已结束。方案符合已知预算、时间和出行边界，票务信息仍需确认。'],empty:['NO MATCH YET / #F7K2','这次，还没找到合适的。','目前没有候选同时满足所有已知硬约束。我们把冲突说清楚，再一起调整。']}
pages.scan=['SCAN TO JOIN','扫一下，就一起说。','扫描朋友分享的房间二维码，也可以上传图片或输入房间号。']
pages.waiting[2]='房间已创建。邀请朋友扫码加入，成员提交偏好后，这里会更新进度。'
const meta=computed(()=>{const page=pages[screen.value]||pages.home;return [page[0].replace('F7K2',state.roomId||'F7K2'),page[1],page[2]]})
const navItems=[['◈','探索场景','home'],['⊞','发起决策','create'],['▣','扫码入房','scan'],['◉','当前房间','waiting']]
const navActive=computed(()=>screen.value==='home'?0:screen.value==='create'?1:screen.value==='scan'?2:3)
const foodCandidates=[
  {name:'木木小馆',detail:'日式洋食 · 静安区 · 人均 ¥98',score:92,tag:'最合拍',rating:'4.8',visual:'food'},
  {name:'青木食堂',detail:'日式简餐 · 静安区 · 人均 ¥105',score:87,tag:'口味相近',rating:'4.6',visual:'food'},
  {name:'漫居意面',detail:'意大利菜 · 长宁区 · 人均 ¥112',score:81,tag:'预算友好',rating:'4.7',visual:'food'}
]
const outingCandidates=[
  {name:'上海城市展馆',detail:'展览艺术 · 黄浦区 · 参考 ¥80',score:91,tag:'最合拍',rating:'4.8',visual:'museum'},
  {name:'愚园路漫步',detail:'城市探索 · 长宁区 · 免费',score:86,tag:'低体力',rating:'4.7',visual:'outing'},
  {name:'西岸艺术中心',detail:'当代展览 · 徐汇区 · 参考 ¥120',score:82,tag:'室内优选',rating:'4.6',visual:'museum'}
]
const viewScene=computed(()=>['out_candidates','out_result'].includes(screen.value)?'outing':['candidates','result'].includes(screen.value)?'food':state.scene)
const candidates=computed(()=>viewScene.value==='outing'?outingCandidates:foodCandidates)
const sortedVotes=computed(()=>state.voteOrder.length?state.voteOrder.map(name=>candidates.value.find(c=>c.name===name)).filter(Boolean):candidates.value)
const winner=computed(()=>viewScene.value==='outing'?(state.vetoed?outingCandidates[1]:outingCandidates[0]):(state.vetoed?foodCandidates[1]:foodCandidates[0]))
const toastMessage=ref('')
const touchVoteIndex=ref(-1)
let toastTimer
function toast(message){toastMessage.value=message;clearTimeout(toastTimer);toastTimer=setTimeout(()=>toastMessage.value='',2600)}
function navigate(target){if(!user.value&&protectedScreens.has(target)){pendingTarget.value=target;target='login'}screen.value=target;history.pushState({screen:target},'',`?screen=${target}`);window.scrollTo({top:0,behavior:'instant'})}
function pop(){const target=new URLSearchParams(location.search).get('screen')||'home';screen.value=!user.value&&protectedScreens.has(target)?'login':target}
onMounted(()=>{window.addEventListener('popstate',pop);window.addEventListener('storage',syncRooms);if(user.value&&requestedScreen==='join'&&pendingInvite.value)applyInvite(pendingInvite.value);if(new URLSearchParams(location.search).has('capture'))document.documentElement.classList.add('capture')})
onUnmounted(()=>{window.removeEventListener('popstate',pop);window.removeEventListener('storage',syncRooms);document.documentElement.classList.remove('capture')})
function chooseScene(scene,fromHome=false){if(!user.value){pendingScene.value=scene;pendingTarget.value='create';navigate('login');return}state.scene=scene;state.sceneSelected=true;if(fromHome)navigate('create')}
function createRoom(){if(!state.roomName.trim()){toast('请先填写房间名称');return}state.roomId=Math.random().toString(36).slice(2,6).toUpperCase();state.submitted=false;state.vetoed=false;state.voteOrder=[];ensureRoom(state.roomId,state.roomName,state.scene);navigate('waiting');shareOpen.value=true}
function submitPreference(){state.submitted=true;markSubmitted();navigate('waiting')}
function joinRoom(){ensureRoom(state.roomId,state.roomName,state.scene);navigate(state.scene==='outing'?'outing':'food')}
function showCandidates(){navigate(state.scene==='outing'?'out_candidates':'candidates')}
function beginVote(){state.voteOrder=candidates.value.map(c=>c.name);navigate('vote')}
function submitVote(){navigate('veto')}
function finish(veto){state.vetoed=veto;navigate(state.scene==='outing'?'out_result':'result')}
function navTo(index){if(index===3&&!state.roomId){toast('请先创建房间或扫码加入');navigate('scan');return}navigate(navItems[index][2])}
function dragStart(event,index){event.dataTransfer.effectAllowed='move';event.dataTransfer.setData('text/plain',String(index))}
function drop(event,index){event.preventDefault();const from=Number(event.dataTransfer.getData('text/plain'));if(Number.isNaN(from)||from===index)return;const order=[...sortedVotes.value.map(c=>c.name)];const [item]=order.splice(from,1);order.splice(index,0,item);state.voteOrder=order}
function moveVote(index,direction){const to=index+direction;if(to<0||to>=sortedVotes.value.length)return;const order=[...sortedVotes.value.map(c=>c.name)];[order[index],order[to]]=[order[to],order[index]];state.voteOrder=order}
async function copyLink(kind='join'){let link=shareUrl.value;if(kind!=='join'){const url=new URL(location.href);url.search=new URLSearchParams({screen:kind,room:state.roomId||'F7K2'}).toString();link=url.href}try{await navigator.clipboard.writeText(link);toast(kind==='join'?'邀请链接已复制':'结果链接已复制')}catch{toast('复制失败，请长按链接手动复制')}}
function selectCandidate(item){state.selectedCandidate=item.name;toast(`已选中 ${item.name}`)}
function setAuthScreen(target){navigate(target)}
function authSuccess(account){user.value=account;const saved=readState();Object.assign(state,structuredClone(defaults),saved,{food:{...defaults.food,...saved.food},outing:{...defaults.outing,...saved.outing}});if(pendingScene.value){state.scene=pendingScene.value;state.sceneSelected=true;pendingScene.value=''}const target=pendingTarget.value;pendingTarget.value='home';if(target==='join'&&pendingInvite.value)applyInvite(pendingInvite.value);else navigate(target);toast(`欢迎，${account.name}`)}
function signOut(){shareOpen.value=false;logout();user.value=null;Object.assign(state,structuredClone(defaults));navigate('home');toast('已退出登录')}
function applyInvite(invite){if(!/^[A-Z0-9]{4,8}$/i.test(invite.room||'')){toast('房间号无效');return}state.roomId=invite.room.toUpperCase();const room=rooms.value[state.roomId];state.roomName=room?.name||invite.name||`朋友的房间 #${state.roomId}`;state.scene=room?.scene|| (invite.scene==='outing'?'outing':'food');pendingInvite.value=null;navigate('join')}
</script>

<template>
  <AuthView v-if="screen==='login'||screen==='register'" :mode="screen" @change="setAuthScreen" @success="authSuccess" />
  <div v-else class="app">
    <aside class="side">
      <div><img class="brand-lockup" :src="brandLogo" alt="怎么说"><div class="brand-note">SAY WHAT YOU REALLY WANT</div></div>
      <nav class="nav" aria-label="主导航"><button v-for="(item,index) in navItems" :key="item[1]" type="button" class="navitem" :class="{active:navActive===index}" @click="navTo(index)"><span class="navicon">{{ item[0] }}</span>{{ item[1] }}</button></nav>
      <div class="side-bottom"><b>每个人的想法，都有位置。</b>扫码入房，匿名表达，认真决定。</div>
      <div class="side-user"><div class="avatar">{{ user?.name?.slice(0,1)||'说' }}</div><span>{{ user?.name||'尚未登录' }}</span><button v-if="user" class="logout-link" type="button" @click="signOut">退出</button><button v-else class="logout-link" type="button" @click="navigate('login')">登录</button></div>
    </aside>
    <main class="main">
      <header class="topbar"><div class="crumb">工作台 / <strong>{{ screen==='home'?'探索':screen==='create'?'创建房间':screen==='scan'?'扫码入房':screen==='join'?'加入房间':'当前房间' }}</strong></div><span v-if="state.roomId&&user&&screen!=='home'&&screen!=='create'&&screen!=='scan'" class="pill">● 房间 #{{ state.roomId }}</span></header>
      <header class="mobile-head"><img class="brand-lockup" :src="brandLogo" alt="怎么说"><button class="room mobile-account" type="button" @click="user?signOut():navigate('login')">{{ user?`${user.name} · 退出`:'登录 / 注册' }}</button></header>
      <div class="content" :class="`screen-${screen}`">
        <div v-if="liveMode" class="integration-note">当前仅账号接口连接后端；房间和决策页面仍展示前端演示数据，等待后端群与轮次接口上线。</div>
        <div class="eyebrow">{{ meta[0] }}</div>
        <h1 v-if="screen==='home'" class="h1">今天的“随便”，<br>认真一点说。</h1>
        <h1 v-else class="h1">{{ meta[1] }}</h1>
        <p class="sub">{{ meta[2] }}</p>

        <template v-if="screen==='home'">
          <div class="hero"><div class="hero-kicker">A BETTER WAY TO DECIDE <span>✦</span></div><div class="hero-title">想法说出来，<br>答案一起找。</div><p>创建房间，邀请朋友匿名表达。<br>轻松找到大家都愿意的选择。</p><div class="hero-actions"><button class="btn" @click="navigate('create')">创建一个房间 <span aria-hidden="true">↗</span></button><button class="hero-scan" @click="navigate('scan')">已有邀请？加入房间 <span aria-hidden="true">→</span></button></div></div>
          <div class="gap"></div><div class="row"><h2 class="section-title">从这里开始</h2><span style="font-size:12px;color:#86939a">查看全部场景　→</span></div>
          <div class="grid3"><SceneCard title="吃什么" description="把口味和忌口都说清楚" variant="food-scene" @select="chooseScene('food',true)"/><SceneCard title="去哪玩" description="周末去处，大家一起选" variant="outing-scene" @select="chooseScene('outing',true)"/><SceneCard title="更多场景" description="看电影 · 玩桌游 · 新想法" variant="other-scene" @select="toast('更多场景即将开放')"/></div>
          <div class="home-footnote">匿名表达 · 公平匹配 · 一次否决</div>
        </template>

        <template v-else-if="screen==='scan'"><ScanRoom @found="applyInvite" /></template>

        <template v-else-if="screen==='create'">
          <div class="grid2"><div class="card pad"><div class="stepper"><i class="step active"></i><i class="step"></i><i class="step"></i></div><h2 class="section-title">这次要决定什么？</h2>
            <div class="grid2" style="grid-template-columns:1fr 1fr"><SceneCard title="吃什么" description="聚餐与餐厅" variant="food-scene" :selected="viewScene==='food'" @select="chooseScene('food')"/><SceneCard title="去哪玩" description="单个地点或活动" variant="outing-scene" :selected="state.scene==='outing'" @select="chooseScene('outing')"/></div>
            <div class="divider"></div><div class="form-grid"><div class="formblock"><label>房间名称</label><input v-model="state.roomName" class="field-input"></div></div>
            <details class="mobile-create-details"><summary>更多设置 <span>城市、时间与收集截止</span></summary><div class="form-grid"><div class="formblock"><label>所在城市</label><input v-model="state.city" class="field-input" placeholder="选填，例如上海"></div><div class="formblock"><label>计划时间</label><input v-model="state.plannedTime" class="field-input" placeholder="选填，例如周六 19:00"></div><div class="formblock"><label>收集截止</label><input v-model="state.deadline" class="field-input" placeholder="选填，例如今天 18:30"></div></div></details>
            <div class="gap"></div><div class="row"><span style="font-size:12px;color:#8b979d">创建后立即生成邀请二维码</span><button class="btn" @click="createRoom">创建房间　→</button></div>
          </div><div class="card pad"><h3 class="section-title">接下来会发生什么</h3><div class="timeline"><div class="done">创建房间</div><div>收集偏好</div><div>匿名决策</div><div>得出结果</div></div><div class="summary"><b>放心说，其他人看不到你的答案。</b><br>每位成员都会收到一张匿名身份卡，用来提交偏好、投票和使用一次否决权。</div><div class="gap"></div><h3 class="mini-title">推荐设置</h3><p class="sub" style="margin:0">2 至 10 人的小组体验最佳。设定明确的截止时间，通常能更快做出决定。</p></div></div>
        </template>

        <template v-else-if="screen==='join'">
          <div class="grid2"><div class="card pad"><div class="row"><span class="tag">正在收集偏好</span><span class="room-id">房间 #{{ state.roomId||'F7K2' }}</span></div><div class="gap"></div><h2 style="font-size:27px;margin:0 0 8px">{{ state.roomName }}</h2><p class="sub">朋友邀请你一起决定。登录身份用于区分参与者，偏好和投票仍匿名。</p><div class="facts"><div class="fact"><b>{{ viewScene==='food'?'吃什么':'去哪玩' }}</b><span>本次场景</span></div><div class="fact"><b>{{ members.length }} 人</b><span>已加入</span></div><div class="fact"><b>{{ state.deadline||'待定' }}</b><span>提交截止</span></div></div><div class="gap"></div><button class="btn" @click="joinRoom">加入并填写偏好　→</button></div><div class="card pad join-explain"><h3 class="section-title">参与方式</h3><div class="timeline"><div class="current">加入房间</div><div>说出偏好</div><div>参与投票</div><div>确定结果</div></div><div class="summary"><b>登录身份与匿名答案分开。</b><br>朋友可以看到参与进度，但不会看到你的个人偏好和选票。</div></div></div>
        </template>

        <template v-else-if="screen==='food' || screen==='outing'">
          <div class="grid2"><div class="card pad"><div class="stepper"><i class="step active"></i><i class="step active"></i><i class="step"></i></div><h2 class="section-title">{{ screen==='food'?'你的用餐偏好':'你的出游偏好' }}</h2>
            <template v-if="screen==='food'"><div class="formblock"><label>今天想吃什么　<span style="color:#a6b0b1">可多选</span></label><ChipGroup v-model="state.food.wants" :items="['川湘菜','家常菜','日料','火锅','烧烤','意大利菜','东南亚菜','素食','都可以']" exclusive="都可以" custom-placeholder="想吃其他的？输入后按回车"/></div><div class="divider"></div><div class="formblock"><label>坚决不吃什么</label><ChipGroup v-model="state.food.avoids" :items="['太辣','生食','海鲜','内脏','花生/坚果','乳制品','牛羊肉','没有']" exclusive="没有" custom-placeholder="其他忌口或过敏？输入后按回车"/></div><div class="divider"></div><div class="form-grid"><div class="formblock"><label>人均预算上限</label><input v-model="state.food.budget" class="field-input"></div><div class="formblock"><label>最长出行时间</label><input v-model="state.food.travel" class="field-input"></div><div class="formblock full"><label>你的出发位置</label><input v-model="state.food.origin" class="field-input"></div></div><div class="gap"></div><div class="formblock"><label>是否接受排队</label><ChipGroup v-model="state.food.queue" :items="['不接受','最多 15 分钟','最多 30 分钟','可以等等']" custom-placeholder="例如：最多 45 分钟" single/></div></template>
            <template v-else><div class="formblock"><label>更喜欢哪种体验</label><ChipGroup v-model="state.outing.interests" :items="['展览艺术','自然散步','密室桌游','城市探索','运动体验','咖啡探店','看电影']" custom-placeholder="其他想玩的？输入后按回车"/></div><div class="gap"></div><div class="formblock"><label>对环境和强度的要求</label><ChipGroup v-model="state.outing.needs" :items="['室内优先','户外优先','低体力','无障碍','不想排队','都可以']" exclusive="都可以" custom-placeholder="其他出行要求？输入后按回车"/></div><div class="divider"></div><div class="form-grid"><div class="formblock"><label>总预算上限</label><input v-model="state.outing.budget" class="field-input"></div><div class="formblock"><label>最长出行时间</label><input v-model="state.outing.travel" class="field-input"></div><div class="formblock"><label>可用时段</label><input v-model="state.outing.period" class="field-input"></div><div class="formblock"><label>你的出发位置</label><input v-model="state.outing.origin" class="field-input"></div></div></template>
            <div class="gap"></div><div class="row"><span style="font-size:12px;color:#87959a">{{ screen==='food'?'预计 40 秒完成':'只选择一个游玩地点' }}</span><button class="btn" @click="submitPreference">匿名提交　→</button></div>
          </div><div class="card pad preference-help"><div class="tag">仅自己可见</div><div class="gap"></div><h3 class="section-title">{{ screen==='food'?'说得越清楚，越容易选对。':'先照顾边界，再寻找惊喜。' }}</h3><p class="sub">{{ screen==='food'?'预算和忌口会优先用于排除不合适的店，菜系喜好用于排序。':'可用时间、预算和最长出行时间会先用于筛选。' }}</p><div class="summary"><b>匿名提交</b><br>房间只显示提交进度，不公开是谁填写了什么。</div></div></div>
        </template>

        <template v-else-if="screen==='waiting'">
          <div class="grid2"><div class="card pad"><div class="row"><div><div class="label">收集进度</div><div class="count">{{ submittedCount }} / {{ members.length }} <span>人已提交</span></div></div><span class="tag">房间 #{{ state.roomId||'F7K2' }}</span></div><div class="gap"></div><div class="progress"><i :style="{width:members.length?`${submittedCount/members.length*100}%`:'0%'}"></i></div><div class="gap"></div><div v-for="(member,index) in members" :key="member.id" class="member"><div class="avatar">{{ String.fromCharCode(65+index) }}</div><div><div class="mname">匿名朋友 {{ String.fromCharCode(65+index) }}</div><div class="mtime">{{ member.submitted?'已提交偏好':'等待提交' }}</div></div><span class="tag" :class="{warn:!member.submitted}" style="margin-left:auto">{{ member.submitted?'已完成':'未提交' }}</span></div><div class="waiting-next"><button v-if="!selfSubmitted" class="btn" @click="navigate(state.scene==='outing'?'outing':'food')">填写我的偏好　→</button><button v-else class="btn" @click="showCandidates">预览候选方案　→</button></div></div><div class="card pad invite-card"><div class="auth-eyebrow">INVITE FRIENDS</div><h3 class="section-title">邀请朋友加入</h3><p class="sub">分享专属二维码，朋友扫码并登录后即可进入房间。</p><button class="qr-preview" type="button" @click="shareOpen=true"><span>▣</span><b>查看房间二维码</b><small>房间号 #{{ state.roomId||'F7K2' }}</small></button><div class="share-actions"><button class="btn dark" @click="shareOpen=true">分享房间　↗</button><button class="btn ghost" @click="copyLink()">复制链接</button></div></div></div>
        </template>

        <template v-else-if="screen==='candidates' || screen==='out_candidates'">
          <div class="row" style="margin-bottom:18px"><div class="chips"><span class="chip on">全部候选</span><span class="chip">{{ screen==='candidates'?'更近':'室内优先' }}</span><span class="chip">{{ screen==='candidates'?'更省钱':'轻松一点' }}</span></div><button class="btn ghost small" @click="toast('候选已通过已知硬约束检查；缺失信息标为待确认。')">筛选说明　↗</button></div>
          <div class="grid2"><div><div class="grid3"><CandidateCard v-for="item in candidates" :key="item.name" :item="item" :selected="state.selectedCandidate===item.name" @select="selectCandidate"/></div><div class="gap"></div><div class="note">{{ screen==='candidates'?'“木木小馆”的实时排队情况尚未核实；投票前可电话确认。':'开放时间与门票余量需以场馆当日信息为准。' }}</div><div class="gap"></div><button class="btn" @click="beginVote">开始匿名投票　→</button></div><div class="card pad"><div class="row"><h3 class="section-title">位置预览</h3><span style="font-size:11px;color:#8f9b9e">上海 · {{ screen==='candidates'?'静安附近':'市中心' }}</span></div><MapPreview/><div class="gap"></div><div class="row"><span style="font-size:12px;color:#75838b">{{ screen==='candidates'?'共同出发区域':'从各自位置出发' }}</span><span class="tag">路线已估算</span></div></div></div>
        </template>

        <template v-else-if="screen==='vote'">
          <div class="grid2"><div class="card pad"><div class="row"><h2 class="section-title">我的排序</h2><span class="tag">仅自己可见</span></div><div v-for="(item,index) in sortedVotes" :key="item.name" class="ballot" :class="{'touch-active':touchVoteIndex===index}" draggable="true" @click="touchVoteIndex=index" @dragstart="dragStart($event,index)" @dragover.prevent @drop="drop($event,index)"><div class="rank">{{ index+1 }}</div><div><b>{{ item.name }}</b><small>{{ item.detail }}</small></div><div class="drag">⋮⋮</div><div class="vote-arrows"><button type="button" :disabled="index===0" @click="moveVote(index,-1)">↑</button><button type="button" :disabled="index===sortedVotes.length-1" @click="moveVote(index,1)">↓</button></div></div><div class="gap"></div><div class="row"><span style="font-size:12px;color:#91a0a5">提交后，在截止前仍可修改</span><button class="btn" @click="submitVote">提交我的选票　→</button></div></div><div><div class="card pad"><h3 class="section-title">这轮投票如何计算？</h3><p class="sub">先保证候选没有已知的硬约束冲突，再照顾最不满意成员的体验，最后参考大家的排序。</p><div class="summary"><b>你的选择，不会被公开归属。</b><br>房间只显示总进度与最终结果，不显示个人选票。</div></div><div class="gap"></div><div class="card pad"><div class="row"><div><div class="label">投票进度</div><b style="font-size:23px">2 / 4</b></div><span class="tag warn">等待其他成员</span></div></div></div></div>
        </template>

        <template v-else-if="screen==='veto'">
          <div class="grid2"><div><div class="winner"><div class="smallcap">暂定结果 · {{ viewScene==='food'?'92%':'91%' }} 群体匹配</div><h2>{{ viewScene==='food'?'木木小馆':'上海城市展馆' }}</h2><p>{{ viewScene==='food'?'日式洋食 · 静安区 · 人均参考 ¥98':'展览艺术 · 黄浦区 · 参考门票 ¥80' }}</p></div><div class="gap"></div><div class="card pad"><h3 class="section-title">为什么是这里？</h3><div class="facts"><div class="fact"><b>4 / 4</b><span>{{ viewScene==='food'?'无已知忌口冲突':'时间预算可行' }}</span></div><div class="fact"><b>{{ viewScene==='food'?'¥98':'¥80' }}</b><span>{{ viewScene==='food'?'参考人均消费':'参考门票价格' }}</span></div><div class="fact"><b>{{ viewScene==='food'?'16 分钟':'28 分钟' }}</b><span>{{ viewScene==='food'?'预计步行时间':'预计地铁时间' }}</span></div></div><div class="gap"></div><div class="note">{{ viewScene==='food'?'实时排队尚待确认，请在出发前核实。':'开放时间和余票尚待确认，请在出发前核实。' }}</div></div></div><div class="card pad"><div class="tag warn">你还有 1 次否决权</div><div class="gap"></div><h3 class="section-title">你的最后选择</h3><p class="sub">不需要解释原因。否决后，这个候选将退出本轮计算，系统重新给出结果。</p><button class="btn outline" style="width:100%" @click="finish(true)">匿名否决这个方案</button><div class="gap"></div><button class="btn dark" style="width:100%" @click="finish(false)">我接受，继续等待结果</button><div class="divider"></div><span style="font-size:11px;color:#8c989d">否决倒计时　02:36　·　每人仅可使用一次</span></div></div>
        </template>

        <template v-else-if="screen==='result' || screen==='out_result'">
          <div class="grid2"><div><div class="winner"><div class="smallcap">最终选择 · 4 人参与</div><h2>{{ winner.name }}</h2><p>{{ viewScene==='food'?'日式洋食 · 静安区愚园路 108 号':'展览艺术 · 黄浦区人民大道 100 号' }}</p><div class="gap"></div><button class="btn" @click="toast('导航将在正式接入地图服务后开启')">{{ viewScene==='food'?'打开导航':'查看路线' }}　↗</button></div><div class="gap"></div><div class="card pad"><h3 class="section-title">这次为什么选它</h3><div class="facts"><div class="fact"><b>{{ winner.score }}%</b><span>群体匹配度</span></div><div class="fact"><b>4 / 4</b><span>{{ viewScene==='food'?'无已知忌口冲突':'时间预算可行' }}</span></div><div class="fact"><b>{{ viewScene==='food'?'3 / 4':'室内' }}</b><span>{{ viewScene==='food'?'投票列为前两名':'适合低体力出行' }}</span></div></div><div class="gap"></div><div class="note">{{ state.vetoed?'原暂定方案已被否决，系统按剩余候选重新计票。':viewScene==='food'?'出发前请确认实时排队情况。参考消费可能与实际账单不同。':'请在出发前确认开放时间、门票余量和预约要求。' }}</div></div></div><div><div class="card pad"><h3 class="section-title">接下来</h3><div v-for="(item,index) in (viewScene==='food'?['确认店铺与排队','分享最终结果','出发前打开导航']:['核实场馆信息','分享集合地点','准备出发'])" :key="item" class="member"><div class="avatar">{{ index+1 }}</div><div><div class="mname">{{ item }}</div><div class="mtime">{{ viewScene==='food'?['建议发起人联系商家','让大家知道去哪、何时集合','路线以地图实时信息为准'][index]:['开放时间、票务与预约','建议 13:30 在入口见面','路线以实时信息为准'][index] }}</div></div></div><div class="gap"></div><button class="btn dark" style="width:100%" @click="copyLink(screen)">分享结果　↗</button></div><div class="gap"></div><div class="summary"><b>匿名到最后。</b><br>个人偏好、投票与否决记录不会在结果页公开。</div></div></div>
        </template>

        <template v-else-if="screen==='empty'">
          <div class="grid2"><div class="card pad"><div style="height:180px;border-radius:18px;background:#eef2ed;display:grid;place-items:center;font-size:80px;color:#a5bdb3">◎</div><div class="gap"></div><h2 class="section-title">没有可行候选</h2><p class="sub">现有地点与预算、出行时间的交集为空。系统不会擅自放宽任何人的硬约束。</p><button class="btn" @click="showCandidates">重新搜索候选　→</button></div><div class="card pad"><h3 class="section-title">卡在了哪里？</h3><div class="member"><div class="avatar">¥</div><div><div class="mname">预算上限</div><div class="mtime">当前候选有 5 家超过成员设定上限</div></div></div><div class="member"><div class="avatar">↗</div><div><div class="mname">最长出行时间</div><div class="mtime">当前候选有 3 家超出可接受范围</div></div></div><div class="gap"></div><div class="summary"><b>下一步建议</b><br>尝试扩大搜索区域，或请成员自愿调整自己的约束。任何变更都会重新征求提交者确认。</div></div></div>
        </template>
      </div>
    </main>
    <QrShareDialog :open="shareOpen" :url="shareUrl" :room-id="state.roomId||'F7K2'" :room-name="state.roomName" @close="shareOpen=false" @copy="copyLink()" />
    <div class="bottomnav"><button v-for="(item,index) in navItems" :key="item[1]" type="button" :class="{active:navActive===index}" @click="navTo(index)"><NavIcon :name="item[2]"/>{{ index===0?'探索':index===1?'发起':index===2?'扫码':'房间' }}</button></div>
    <div v-if="toastMessage" class="toast" role="status">{{ toastMessage }}</div>
  </div>
</template>
<style scoped>
.navitem{border:0;background:transparent;text-align:left;width:100%;font-family:inherit;cursor:pointer}.navitem.active{background:#f0f4f1}.vote-arrows{display:flex;gap:3px}.vote-arrows button{border:0;background:#f1f4f1;color:#5d7771;border-radius:6px;padding:3px 6px;cursor:pointer}.vote-arrows button:disabled{opacity:.28;cursor:default}@media(max-width:700px){.vote-arrows{display:none}}
</style>
