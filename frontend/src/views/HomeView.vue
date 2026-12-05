<template>
  <div class="home">
    <!-- 移动端侧边栏遮罩 -->
    <div class="sidebar-mask" :class="{ show: sidebarOpen }" @click="sidebarOpen = false"></div>
    <!-- 侧边栏 -->
    <aside class="sidebar" :class="{ open: sidebarOpen }">
      <div class="brand">☁️ MyZone</div>
      <div class="nav">
        <div v-for="sec in fileSections" :key="sec.key" class="nav-item"
             :class="{ active: section === sec.key }" @click="switchSection(sec.key)">
          <span class="ni">{{ sec.icon }}</span>{{ sec.label }}
        </div>
        <el-divider style="margin:10px 0" />
        <div class="nav-item" :class="{ active: section === 'trash' }" @click="switchSection('trash')">
          <span class="ni">🗑️</span>回收站
        </div>
        <div class="nav-item" :class="{ active: section === 'shares' }" @click="switchSection('shares')">
          <span class="ni">🔗</span>我的分享
        </div>
        <div class="nav-item" @click="openDuplicates">
          <span class="ni">🧬</span>重复文件
        </div>
        <div v-if="auth.isAdmin" class="nav-item" @click="router.push('/admin')">
          <span class="ni">⚙️</span>管理后台
        </div>
      </div>
      <div class="storage" v-if="summary">
        <div class="muted">
          已用 {{ formatSize(summary.usedBytes) }} / {{ formatSize(summary.quotaBytes) }}
        </div>
        <el-progress :percentage="percent" :stroke-width="8" style="margin-top:6px" />
        <!-- 存储分布:按类别占比 -->
        <template v-if="dist.length">
          <div class="dist-bar">
            <span v-for="d in dist" :key="d.key" :style="{ flexGrow: d.size, background: d.color }"
                  :title="`${d.label} ${formatSize(d.size)}(${d.pct}%)`"></span>
          </div>
          <div class="dist-legend">
            <span v-for="d in dist" :key="d.key" :title="formatSize(d.size)">
              <i :style="{ background: d.color }"></i>{{ d.label }}
            </span>
          </div>
        </template>
      </div>
    </aside>

    <!-- 主区域 -->
    <main class="main" @dragover.prevent="dragging = true" @dragleave="dragging = false"
          @drop.prevent="onDrop" :class="{ 'drop-zone-active': dragging }"
          @contextmenu="openCtx($event, null)" @scroll="ctx.visible = false">
      <header class="topbar">
        <el-button class="menu-btn" :icon="Fold" circle @click="sidebarOpen = !sidebarOpen" />
        <div class="crumbs" v-if="section !== 'trash' && section !== 'shares'">
          <el-breadcrumb separator="/">
            <el-breadcrumb-item v-for="(c, i) in breadcrumbs" :key="i">
              <span class="crumb" @click="navigateTo(c.id)">{{ c.name }}</span>
            </el-breadcrumb-item>
          </el-breadcrumb>
        </div>
        <div class="crumbs" v-else>
          <b>{{ section === 'trash' ? '🗑️ 回收站' : '🔗 我的分享' }}</b>
        </div>
        <div class="tools">
          <el-input v-model="keyword" :placeholder="section === 'shares' ? '搜索分享...' : '搜索文件名...'" clearable
                    style="width: 220px" :prefix-icon="Search" @keyup.enter="doSearch" @clear="doSearch" />
          <el-radio-group v-model="shareFilter" size="small" @change="page = 1; load()" v-if="section === 'shares'">
            <el-radio-button value="all">全部 {{ shareStats.total }}</el-radio-button>
            <el-radio-button value="active">有效 {{ shareStats.active }}</el-radio-button>
            <el-radio-button value="invalid">已失效 {{ shareStats.invalid }}</el-radio-button>
          </el-radio-group>
          <el-button type="warning" plain :icon="Delete" @click="purgeInvalidShares"
                     v-if="section === 'shares' && shareStats.invalid > 0">清理已失效</el-button>
          <el-select v-model="sortBy" style="width: 110px" @change="load" v-if="isFileSection">
            <el-option label="按名称" value="name" />
            <el-option label="按大小" value="size" />
            <el-option label="按时间" value="createdAt" />
          </el-select>
          <el-select v-model="sizeFilter" style="width: 118px" @change="page = 1; load()" v-if="isFileSection">
            <el-option label="全部大小" value="all" />
            <el-option label="> 1 MB" :value="1048576" />
            <el-option label="> 100 MB" :value="104857600" />
            <el-option label="> 1 GB" :value="1073741824" />
          </el-select>
          <el-select v-model="timeFilter" style="width: 118px" @change="page = 1; load()" v-if="isFileSection">
            <el-option label="全部时间" :value="0" />
            <el-option label="24 小时内" :value="1" />
            <el-option label="近 7 天" :value="7" />
            <el-option label="近 30 天" :value="30" />
          </el-select>
          <el-tooltip :content="sortDir === 'asc' ? '当前升序,点击切换降序' : '当前降序,点击切换升序'">
            <el-button :icon="sortDir === 'asc' ? CaretTop : CaretBottom" @click="toggleSortDir"
                       v-if="isFileSection" />
          </el-tooltip>
          <el-radio-group v-model="viewMode" size="small" v-if="isFileSection">
            <el-radio-button value="grid">网格</el-radio-button>
            <el-radio-button value="list">列表</el-radio-button>
          </el-radio-group>
          <el-button type="primary" :icon="FolderAdd" @click="mkdir" v-if="isFileSection">新建文件夹</el-button>
          <el-button type="success" :icon="Upload" @click="pickFiles" v-if="isFileSection">上传</el-button>
          <el-button type="danger" plain @click="emptyTrash" v-if="section === 'trash' && items.length">
            清空回收站
          </el-button>
          <el-dropdown>
            <el-button circle>{{ auth.user?.username?.slice(0, 1)?.toUpperCase() || '?' }}</el-button>
            <template #dropdown>
            <el-dropdown-menu>
              <el-dropdown-item disabled>{{ auth.user?.username }}({{ auth.user?.role }})</el-dropdown-item>
              <el-dropdown-item @click="openInvites">我的邀请码</el-dropdown-item>
              <el-dropdown-item @click="pwdDlg.visible = true">修改密码</el-dropdown-item>
              <el-dropdown-item divided @click="toggleDark()">
                🎨 深色 / 浅色模式
              </el-dropdown-item>
              <el-dropdown-item divided @click="logout">退出登录</el-dropdown-item>
            </el-dropdown-menu>
            </template>
          </el-dropdown>
        </div>
      </header>

      <!-- 批量操作条 -->
      <div class="batch-bar" v-if="selection.size > 0 && isFileSection">
        已选 {{ selection.size }} 项
        <el-button size="small" @click="batchMove">移动</el-button>
        <el-button size="small" @click="batchZip">打包下载</el-button>
        <el-button size="small" type="danger" @click="batchDelete">删除</el-button>
        <el-button size="small" link @click="selection.clear()">取消选择</el-button>
        <span class="kbd-hint">Ctrl+A 全选 · Delete 删除 · Esc 取消选择</span>
      </div>
      <div class="batch-bar" v-else-if="section === 'trash' && selection.size > 0">
        已选 {{ selection.size }} 项
        <el-button size="small" @click="batchRestore">还原</el-button>
        <el-button size="small" type="danger" @click="batchPurge">彻底删除</el-button>
        <el-button size="small" link @click="selection.clear()">取消选择</el-button>
      </div>

      <!-- 加载中骨架屏 -->
      <div v-if="loading" class="skeleton-wrap" :class="{ 'sk-grid': viewMode === 'grid' && isFileSection }">
        <template v-if="viewMode === 'grid' && isFileSection">
          <div class="sk-card" v-for="n in 8" :key="n">
            <el-skeleton animated>
              <template #template>
                <el-skeleton-item variant="rect" class="sk-thumb" />
                <el-skeleton-item variant="text" style="width: 80%; display: block; margin: 8px auto 4px" />
              </template>
            </el-skeleton>
          </div>
        </template>
        <el-skeleton v-else animated :rows="8" style="width: 100%" />
      </div>

      <!-- 空状态 -->
      <el-empty v-else-if="(section === 'shares' ? shareRows : items).length === 0" :description="emptyText" />

      <!-- 网格视图 -->
      <div v-else-if="viewMode === 'grid' && isFileSection" class="file-grid">
        <div v-for="item in items" :key="item.id" class="file-card"
             :class="{ selected: selection.has(item.id) }" @click="openItem(item)"
             @contextmenu.prevent.stop="openCtx($event, item)">
          <el-checkbox class="check" :model-value="selection.has(item.id)" @click.stop
                       @change="toggleSelect(item.id)" />
          <div class="more" @click.stop>
            <el-dropdown trigger="click">
              <el-button circle size="small">⋯</el-button>
              <template #dropdown>
                <el-dropdown-menu>
                  <el-dropdown-item v-if="!item.isFolder" @click="downloadOne(item)">下载</el-dropdown-item>
                  <el-dropdown-item v-if="!item.isFolder" @click="openShare(item)">分享</el-dropdown-item>
                  <el-dropdown-item @click="showDetail(item)">详情</el-dropdown-item>
                  <el-dropdown-item @click="renameItem(item)">重命名</el-dropdown-item>
                  <el-dropdown-item @click="moveOne(item)">移动</el-dropdown-item>
                  <el-dropdown-item @click="deleteOne(item)" divided>删除</el-dropdown-item>
                </el-dropdown-menu>
              </template>
            </el-dropdown>
          </div>
          <div class="thumb">
            <img v-if="item.hasThumb && thumbOk[item.id] !== false" :src="fileApi.thumbUrl(item.id)"
                 @error="thumbOk[item.id] = false" loading="lazy" />
            <span v-else>{{ categoryIcon(item) }}</span>
          </div>
          <div class="name" :title="item.name">{{ item.name }}</div>
          <div class="meta">
            {{ item.isFolder ? '文件夹' : formatSize(item.size) }}
            <span v-if="videoTag(item)" class="vtag">{{ videoTag(item) }}</span>
          </div>
        </div>
      </div>

      <!-- 我的分享专用表 -->
      <div v-else-if="section === 'shares'" class="page-card share-panel" style="padding: 0">
        <table class="file-table">
          <thead>
            <tr>
              <th>名称</th>
              <th style="width: 90px">大小</th>
              <th style="width: 96px">提取码</th>
              <th style="width: 84px">状态</th>
              <th style="width: 190px">有效期</th>
              <th style="width: 104px">访问/下载</th>
              <th style="width: 214px">操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="s in shareRows" :key="s.id" :class="{ 'row-off': s.status !== 0 }">
              <td>
                <div class="fname" :class="{ link: s.status === 0 }"
                     @click="s.status === 0 && openSharePage(s)">
                  <span class="icon">{{ s.isFolder ? '📁' : '📦' }}</span>
                  <span :class="{ muted: !s.fileExists }">{{ s.fileName }}</span>
                </div>
                <div class="sub muted">创建于 {{ formatDate(s.createdAt) }}</div>
              </td>
              <td class="muted">{{ s.isFolder ? '-' : formatSize(s.size) }}</td>
              <td>
                <el-tooltip v-if="s.extractCode && s.status === 0" content="点击复制提取码" placement="top">
                  <code class="code-chip" @click="copyText(s.extractCode, '提取码已复制')">{{ s.extractCode }}</code>
                </el-tooltip>
                <span v-else class="muted">{{ s.extractCode || '-' }}</span>
              </td>
              <td>
                <el-tag size="small" :type="shareStatusType(s.status)">{{ shareStatusText(s.status) }}</el-tag>
              </td>
              <td class="muted">{{ shareExpiry(s) }}</td>
              <td class="muted">👁 {{ s.viewCount }} · ⬇ {{ s.downloadCount }}</td>
              <td>
                <template v-if="s.status === 0">
                  <el-button link type="primary" @click="openSharePage(s)">打开</el-button>
                  <el-button link type="primary" @click="copyShare(s)">复制链接</el-button>
                  <el-button link type="danger" @click="cancelShare(s)">取消分享</el-button>
                </template>
                <el-button v-else link type="danger" @click="removeShareRecord(s)">删除记录</el-button>
              </td>
            </tr>
          </tbody>
        </table>
      </div>

      <!-- 列表视图 / 回收站列表 -->
      <div v-else class="page-card" style="padding: 0">
        <table class="file-table">
          <thead>
            <tr>
              <th style="width: 40px"></th>
              <th>名称</th>
              <th style="width: 220px" v-if="section === 'trash' || keyword">位置</th>
              <th style="width: 110px">大小</th>
              <th style="width: 170px">{{ section === 'trash' ? '删除时间' : '修改时间' }}</th>
              <th style="width: 200px">操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="item in items" :key="item.id" @contextmenu.prevent.stop="openCtx($event, item)">
              <td>
                <el-checkbox :model-value="selection.has(item.id)" @change="toggleSelect(item.id)" />
              </td>
              <td>
                <div class="fname" @click="openItem(item)">
                  <span class="icon">{{ categoryIcon(item) }}</span>
                  <span>{{ item.name }}</span>
                  <span v-if="videoTag(item)" class="vtag">{{ videoTag(item) }}</span>
                </div>
              </td>
              <td class="muted" v-if="section === 'trash' || keyword">{{ item.path || '/' }}</td>
              <td class="muted">{{ item.isFolder ? '-' : formatSize(item.size) }}</td>
              <td class="muted">{{ formatDate(item.updatedAt) }}</td>
              <td>
                <template v-if="section === 'trash'">
                  <el-button link type="primary" @click="restoreOne(item)">还原</el-button>
                  <el-button link type="danger" @click="purgeOne(item)">彻底删除</el-button>
                </template>
                <template v-else>
                  <el-button v-if="!item.isFolder" link type="primary" @click="downloadOne(item)">下载</el-button>
                  <el-button v-if="!item.isFolder" link type="primary" @click="openShare(item)">分享</el-button>
                  <el-button link @click="showDetail(item)">详情</el-button>
                  <el-button link @click="renameItem(item)">改名</el-button>
                  <el-button link @click="moveOne(item)">移动</el-button>
                  <el-button link type="danger" @click="deleteOne(item)">删除</el-button>
                </template>
              </td>
            </tr>
          </tbody>
        </table>
      </div>

      <!-- 分页 -->
      <div style="display:flex; justify-content:center; margin-top: 16px" v-if="total > size">
        <el-pagination background layout="prev, pager, next" :total="total" :page-size="size"
                       :current-page="page" @current-change="(p: number) => { page = p; load() }" />
      </div>
    </main>

    <!-- 视频转码面板 -->
    <el-dialog v-model="transDlg.visible" :title="transDlg.name" width="480px" @close="stopPoll">
      <el-alert type="warning" :closable="false"
                title="该视频编码浏览器无法直接播放(如 H.265/mkv/avi)" />
      <div v-if="transDlg.status === 1 || transDlg.status === 2" style="margin-top: 14px">
        <el-progress :percentage="transDlg.progress" :stroke-width="10" />
        <div class="muted" style="margin-top: 6px">
          {{ transDlg.status === 1 ? '排队中...' : '转码进行中(H.264 MP4)' }} · 转码期间不影响其他功能
        </div>
        <el-button size="small" style="margin-top: 10px" @click="cancelTrans">取消转码</el-button>
      </div>
      <div v-else-if="transDlg.status === 4" style="margin-top: 14px">
        <el-alert type="error" :closable="false" title="上次转码失败或已取消,可重试" />
        <el-button type="primary" size="small" style="margin-top: 10px" @click="startTrans">重新转码</el-button>
      </div>
      <div v-else style="margin-top: 14px">
        <div class="muted">转码为 H.264 MP4 后即可在线播放,原片保留可随时下载。</div>
        <el-button type="primary" style="margin-top: 10px" :loading="transDlg.starting" @click="startTrans">
          开始转码
        </el-button>
      </div>
    </el-dialog>

    <!-- 视频预览 -->
    <el-dialog v-model="videoDlg.visible" :title="videoDlg.name" width="860px" destroy-on-close top="6vh">
      <video v-if="videoDlg.visible" :src="videoDlg.url" controls autoplay style="width: 100%; max-height: 70vh; border-radius: 6px; background: #000" />
    </el-dialog>

    <!-- 音频预览 -->
    <el-dialog v-model="audioDlg.visible" :title="audioDlg.name" width="460px" destroy-on-close>
      <audio v-if="audioDlg.visible" :src="audioDlg.url" controls autoplay style="width: 100%" />
    </el-dialog>

    <!-- PDF 预览 -->
    <el-dialog v-model="pdfDlg.visible" :title="pdfDlg.name" width="900px" destroy-on-close top="4vh">
      <iframe v-if="pdfDlg.visible" :src="pdfDlg.url" style="width: 100%; height: 74vh; border: none; border-radius: 6px" />
    </el-dialog>
    <!-- Office 文档在线预览(docx / xlsx) -->
    <el-dialog v-model="officeDlg.visible" :title="officeDlg.name" width="960px" destroy-on-close top="4vh">
      <OfficePreview v-if="officeDlg.visible" :kind="officeDlg.kind" :url="officeDlg.url"
                     :download-url="officeDlg.downloadUrl" />
    </el-dialog>

    <!-- 文本预览 / 在线编辑 -->
    <el-dialog v-model="textDlg.visible" :title="textDlg.name" width="820px" destroy-on-close top="5vh">
      <pre v-if="!textDlg.editing" style="max-height: 70vh; overflow: auto; white-space: pre-wrap; word-break: break-all; font-size: 13px; background: #fafafa; padding: 14px; border-radius: 6px">{{ textDlg.content }}</pre>
      <el-input v-else v-model="textDlg.editContent" type="textarea" :rows="22" style="font-size: 13px" />
      <template #footer>
        <el-button v-if="!textDlg.editing" type="primary" @click="startTextEdit">编辑</el-button>
        <el-button v-if="textDlg.editing" @click="textDlg.editing = false">取消</el-button>
        <el-button v-if="textDlg.editing" type="primary" :loading="textDlg.saving" @click="saveTextEdit">保存</el-button>
      </template>
    </el-dialog>

    <!-- 文件详情 -->
    <el-dialog v-model="detailDlg.visible" :title="detailDlg.item?.name || '文件详情'" width="500px">
      <el-descriptions :column="1" border size="small" v-if="detailDlg.item">
        <el-descriptions-item label="类型">
          {{ categoryIcon(detailDlg.item) }} {{ typeName(detailDlg.item) }}
        </el-descriptions-item>
        <el-descriptions-item label="大小">{{ detailDlg.item.isFolder ? '-' : formatSize(detailDlg.item.size) }}</el-descriptions-item>
        <el-descriptions-item label="MIME" v-if="detailDlg.item.mime">{{ detailDlg.item.mime }}</el-descriptions-item>
        <el-descriptions-item label="SHA-256" v-if="detailDlg.item.sha256">
          <span class="sha-mono" :title="detailDlg.item.sha256">{{ detailDlg.item.sha256.slice(0, 32) }}…</span>
          <el-button link size="small" type="primary" @click="copySha(detailDlg.item!.sha256!)">复制</el-button>
        </el-descriptions-item>
        <el-descriptions-item label="修改时间">{{ formatDate(detailDlg.item.updatedAt) }}</el-descriptions-item>
        <el-descriptions-item label="位置" v-if="detailDlg.item.path">{{ detailDlg.item.path }}</el-descriptions-item>
      </el-descriptions>
    </el-dialog>

    <!-- 重复文件 -->
    <el-dialog v-model="dupDlg.visible" title="🧬 重复文件检测" width="720px">
      <el-alert v-if="!dupDlg.loading && dupDlg.groups.length === 0" type="success" :closable="false"
                title="没有发现重复文件,空间很干净" />
      <div v-for="g in dupDlg.groups" :key="g.sha256" class="dup-group">
        <div class="dup-head">
          <span class="dup-size">{{ formatSize(g.size) }}</span> × {{ g.items.length }} 个副本
          <span class="muted">· 共浪费 {{ formatSize(g.size * (g.items.length - 1)) }}</span>
        </div>
        <el-table :data="g.items" size="small">
          <el-table-column label="文件" min-width="200">
            <template #default="{ row }">
              <div class="fname"><span class="icon">{{ categoryIcon(row) }}</span>{{ row.name }}
                <span class="muted" style="margin-left:6px">{{ row.path }}</span>
              </div>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="110">
            <template #default="{ row }">
              <el-button link type="danger" size="small" @click="trashDuplicate(row.id)">移入回收站</el-button>
            </template>
          </el-table-column>
        </el-table>
      </div>
      <div v-if="dupDlg.loading" style="padding: 30px; text-align: center">
        <el-icon class="is-loading" :size="26"><LoadingIcon /></el-icon>
      </div>
    </el-dialog>

    <!-- 我的邀请码 -->
    <el-dialog v-model="inviteDlg.visible" title="我的邀请码" width="460px">
      <el-alert :type="auth.isAdmin ? 'info' : 'warning'" :closable="false"
                :title="auth.isAdmin ? '管理员账号,生成数量不限' : `普通用户最多生成 5 个邀请码,已生成 ${inviteDlg.generated} 个`" />
      <div style="display: flex; align-items: center; gap: 10px; margin-top: 14px">
        <el-input-number v-model="inviteDlg.count" :min="1" :max="genMax" size="small" style="width: 110px" />
        <el-button type="primary" :loading="inviteDlg.saving" @click="generateInvite">生成</el-button>
        <span class="muted">每个邀请码可注册一个新账号</span>
      </div>
      <el-table :data="inviteDlg.items" size="small" max-height="260" style="margin-top: 12px" empty-text="还没有生成过邀请码">
        <el-table-column prop="code" label="邀请码" min-width="110" />
        <el-table-column label="状态" width="80">
          <template #default="{ row }">
            <el-tag :type="row.usedBy ? 'info' : 'success'" size="small">{{ row.usedBy ? '已用' : '可用' }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="" width="70">
          <template #default="{ row }">
            <el-button v-if="!row.usedBy" link type="primary" size="small"
                       @click="copyText(row.code, '邀请码已复制')">复制</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-dialog>

    <!-- 修改密码 -->
    <el-dialog v-model="pwdDlg.visible" title="修改密码" width="380px">
      <el-form label-width="80px">
        <el-form-item label="原密码">
          <el-input v-model="pwdDlg.old" type="password" show-password />
        </el-form-item>
        <el-form-item label="新密码">
          <el-input v-model="pwdDlg.next" type="password" show-password placeholder="至少 6 位" />
        </el-form-item>
        <el-form-item label="确认新密码">
          <el-input v-model="pwdDlg.confirm" type="password" show-password @keyup.enter="doChangePassword" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="pwdDlg.visible = false">取消</el-button>
        <el-button type="primary" :loading="pwdDlg.saving" @click="doChangePassword">保存</el-button>
      </template>
    </el-dialog>

    <!-- 图片大图查看 -->
    <el-image-viewer v-if="viewer.visible" :url-list="viewer.urls" :initial-index="viewer.index"
                     @close="viewer.visible = false" />

    <!-- 右键菜单 -->
    <Teleport to="body">
      <Transition name="ctx">
        <div v-if="ctx.visible" ref="ctxRef" class="ctx-menu"
             :style="{ left: ctx.x + 'px', top: ctx.y + 'px' }" @contextmenu.prevent @click.stop>
          <div v-for="a in ctxActions" :key="a.key" class="ctx-item" :class="{ danger: a.danger, divided: a.divided }"
               @click="ctxDo(a.key)">
            <el-icon :size="15"><component :is="a.icon" /></el-icon>
            <span>{{ a.label }}</span>
          </div>
        </div>
      </Transition>
    </Teleport>

    <MoveDialog ref="moveDialog" />
    <ShareDialog ref="shareDialog" />
    <UploadManager />
    <input type="file" multiple ref="fileInput" style="display: none" @change="onPicked" />
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import type { Component } from 'vue'
import {
  Search, FolderAdd, Upload, CaretTop, CaretBottom, Fold, Delete, Loading as LoadingIcon,
  View, Download, Share, InfoFilled, EditPen, RefreshLeft, Refresh
} from '@element-plus/icons-vue'
import { fileApi } from '../api/file'
import { shareApi } from '../api/share'
import type { ShareFilter } from '../api/share'
import { authApi } from '../api/auth'
import { inviteApi } from '../api/invite'
import type { MyInvite } from '../api/invite'
import type { FileItem, ShareItem, ShareStats, StorageSummary, Breadcrumb } from '../types'
import { useAuthStore } from '../stores/auth'
import { useUploadStore } from '../stores/upload'
import {
  formatSize, formatDate, categoryIcon, isImage, isVideo, isAudio, isPdf, isText,
  isOfficeDoc, officeKind
} from '../utils/format'
import { toggleDark } from '../utils/theme'
import MoveDialog from '../components/MoveDialog.vue'
import ShareDialog from '../components/ShareDialog.vue'
import UploadManager from '../components/UploadManager.vue'
import OfficePreview from '../components/OfficePreview.vue'

const router = useRouter()
const auth = useAuthStore()
const upload = useUploadStore()

type Section = 'all' | 'image' | 'video' | 'audio' | 'document' | 'trash' | 'shares'
const fileSections = [
  { key: 'all', label: '全部文件', icon: '🏠' },
  { key: 'image', label: '图片', icon: '🖼️' },
  { key: 'video', label: '视频', icon: '🎬' },
  { key: 'audio', label: '音频', icon: '🎵' },
  { key: 'document', label: '文档', icon: '📄' }
] as const

const section = ref<Section>('all')
const sidebarOpen = ref(false)
const parentId = ref<number | null>(null)
const breadcrumbs = ref<Breadcrumb[]>([{ id: null, name: '全部文件' }])
const items = ref<any[]>([])
const total = ref(0)
const page = ref(1)
const size = 50
const keyword = ref('')
const searchMode = ref(false)
const viewMode = ref<'grid' | 'list'>('grid')
const sortBy = ref('name')
const sortDir = ref<'asc' | 'desc'>('asc')
const sizeFilter = ref<'all' | number>('all')
const timeFilter = ref(0)
const loading = ref(false)
const selection = reactive(new Set<number>())
const thumbOk = reactive<Record<number, boolean>>({})
const summary = ref<StorageSummary | null>(null)
const dragging = ref(false)
const moveDialog = ref()
const shareDialog = ref()
const fileInput = ref()

const videoDlg = reactive({ visible: false, name: '', url: '' })
const audioDlg = reactive({ visible: false, name: '', url: '' })
const pdfDlg = reactive({ visible: false, name: '', url: '' })
const officeDlg = reactive({
  visible: false, name: '', kind: 'docx' as 'docx' | 'xlsx', url: '', downloadUrl: ''
})
const textDlg = reactive({ visible: false, name: '', content: '', fileId: 0, editing: false, editContent: '', saving: false })
const pwdDlg = reactive({ visible: false, old: '', next: '', confirm: '', saving: false })
const transDlg = reactive({
  visible: false, name: '', fileId: 0,
  status: null as number | null, progress: 0, starting: false,
  timer: 0 as ReturnType<typeof setInterval> | 0
})
const detailDlg = reactive({ visible: false, item: null as FileItem | null })
const inviteDlg = reactive({ visible: false, count: 1, generated: 0, items: [] as MyInvite[], saving: false })
const genMax = computed(() => (auth.isAdmin ? 20 : Math.max(1, 5 - inviteDlg.generated)))
const viewer = reactive({ visible: false, urls: [] as string[], index: 0 })
const shareFilter = ref<ShareFilter>('all')
const shareStats = ref<ShareStats>({ total: 0, active: 0, invalid: 0 })

const isFileSection = computed(() => section.value !== 'trash' && section.value !== 'shares')
/** 分享页签:状态由服务端筛选,关键字按名称在前端过滤 */
const shareRows = computed<ShareItem[]>(() => {
  const kw = keyword.value.trim().toLowerCase()
  const rows = items.value as ShareItem[]
  return kw ? rows.filter((s) => s.fileName.toLowerCase().includes(kw)) : rows
})
const percent = computed(() => {
  if (!summary.value || !summary.value.quotaBytes) return 0
  return Math.min(100, Math.round((summary.value.usedBytes / summary.value.quotaBytes) * 100))
})

const CATEGORY_META: Record<string, { label: string; color: string }> = {
  IMAGE: { label: '图片', color: '#409eff' },
  VIDEO: { label: '视频', color: '#9b6bff' },
  AUDIO: { label: '音频', color: '#36cfc9' },
  DOCUMENT: { label: '文档', color: '#e6a23c' },
  OTHER: { label: '其他', color: '#909399' }
}
/** 侧边栏存储分布:按类别占用占比(仅列出有占用的类别) */
const dist = computed(() => {
  const s = summary.value
  if (!s || !s.categorySize || s.usedBytes <= 0) return []
  return Object.entries(s.categorySize)
    .filter(([, size]) => size > 0)
    .sort((a, b) => b[1] - a[1])
    .map(([key, size]) => ({
      key, size,
      label: CATEGORY_META[key]?.label || key,
      color: CATEGORY_META[key]?.color || '#909399',
      pct: Math.min(100, Math.round((size / s.usedBytes) * 100))
    }))
})
const emptyText = computed(() => {
  if (section.value === 'trash') return '回收站是空的'
  if (section.value === 'shares') {
    if (keyword.value.trim()) return `没有找到「${keyword.value.trim()}」相关的分享`
    if (shareFilter.value === 'active') return '没有生效中的分享'
    if (shareFilter.value === 'invalid') return '没有已失效的分享'
    return '还没有创建分享,在文件上点「⋯ → 分享」即可生成链接'
  }
  if (searchMode.value) return `没有找到「${keyword.value}」相关文件`
  return '这里空空如也,上传一些文件吧'
})

onMounted(async () => {
  await refreshSummary()
  await load()
  upload.onCompleted(() => {
    refreshSummary()
    load()
  })
  window.addEventListener('keydown', onKeydown)
  window.addEventListener('click', closeCtx)
  window.addEventListener('resize', closeCtx)
})

onBeforeUnmount(() => {
  window.removeEventListener('keydown', onKeydown)
  window.removeEventListener('click', closeCtx)
  window.removeEventListener('resize', closeCtx)
})

async function refreshSummary() {
  try {
    summary.value = await fileApi.summary()
  } catch { /* ignore */ }
}

async function switchSection(sec: Section) {
  section.value = sec
  parentId.value = null
  searchMode.value = false
  keyword.value = ''
  page.value = 1
  selection.clear()
  ctx.visible = false
  breadcrumbs.value = [{ id: null, name: '全部文件' }]
  if (sec === 'all') {
    viewMode.value = 'grid'
  }
  await load()
}

async function load() {
  loading.value = true
  selection.clear()
  try {
    if (section.value === 'trash') {
      const r = await fileApi.trashList(page.value, size)
      items.value = r.records
      total.value = r.total
    } else if (section.value === 'shares') {
      const [r, st] = await Promise.all([shareApi.list(page.value, size, shareFilter.value), shareApi.stats()])
      items.value = r.records
      total.value = r.total
      shareStats.value = st
      // 末页记录被清理后回退一页
      if (items.value.length === 0 && page.value > 1) {
        page.value--
        return load()
      }
    } else {
      const r = await fileApi.list({
        parentId: searchMode.value ? undefined : parentId.value,
        category: section.value === 'all' ? undefined : section.value.toUpperCase(),
        keyword: searchMode.value ? keyword.value : undefined,
        page: page.value, size,
        sortBy: sortBy.value, sortOrder: sortDir.value,
        minSize: sizeFilter.value === 'all' ? undefined : sizeFilter.value,
        recentDays: timeFilter.value || undefined
      })
      items.value = r.records
      total.value = r.total
      if (!searchMode.value && parentId.value !== null) {
        breadcrumbs.value = await fileApi.breadcrumbs(parentId.value)
      } else if (!searchMode.value) {
        breadcrumbs.value = [{ id: null, name: '全部文件' }]
      }
    }
  } finally {
    loading.value = false
  }
}

function toggleSortDir() {
  sortDir.value = sortDir.value === 'asc' ? 'desc' : 'asc'
  load()
}

function typeName(item: FileItem): string {
  if (item.isFolder) return '文件夹'
  const map: Record<string, string> = {
    IMAGE: '图片', VIDEO: '视频', AUDIO: '音频', DOCUMENT: '文档', OTHER: '文件'
  }
  return map[item.category] || '文件'
}

function showDetail(item: FileItem) {
  detailDlg.item = item
  detailDlg.visible = true
}

async function copySha(sha: string) {
  try {
    await navigator.clipboard.writeText(sha)
    ElMessage.success('SHA-256 已复制')
  } catch {
    ElMessage.warning('复制失败')
  }
}

function doSearch() {
  if (section.value === 'shares') return // 分享页关键字为前端过滤,无需请求
  if (keyword.value.trim()) {
    searchMode.value = true
    section.value = 'all'
    page.value = 1
  } else {
    searchMode.value = false
    page.value = 1
  }
  load()
}

async function navigateTo(id: number | null) {
  searchMode.value = false
  keyword.value = ''
  parentId.value = id
  page.value = 1
  await load()
}

function openItem(item: FileItem) {
  if (item.isFolder) {
    if (section.value !== 'all') {
      switchSection('all')
    }
    navigateTo(item.id)
    return
  }
  if (isImage(item)) {
    const imageItems = items.value.filter((i) => isImage(i))
    viewer.urls = imageItems.map((i) => fileApi.rawUrl(i.id))
    viewer.index = Math.max(0, imageItems.findIndex((i) => i.id === item.id))
    viewer.visible = true
  } else if (isVideo(item)) {
    // 不可直播且尚无转码版 → 打开转码面板;有转码版 → 播转码版;否则直接播原片
    if (item.playable === false && item.transcodeStatus !== 3) {
      openTranscode(item)
      return
    }
    if (item.transcodeStatus === 3) {
      videoDlg.name = item.name + '(转码版)'
      videoDlg.url = fileApi.transcodeRawUrl(item.id)
      videoDlg.visible = true
      return
    }
    videoDlg.name = item.name
    videoDlg.url = fileApi.rawUrl(item.id)
    videoDlg.visible = true
  } else if (isAudio(item)) {
    audioDlg.name = item.name
    audioDlg.url = fileApi.rawUrl(item.id)
    audioDlg.visible = true
  } else if (isPdf(item)) {
    pdfDlg.name = item.name
    pdfDlg.url = fileApi.rawUrl(item.id)
    pdfDlg.visible = true
  } else if (isOfficeDoc(item)) {
    officeDlg.name = item.name
    officeDlg.kind = officeKind(item.name)
    officeDlg.url = fileApi.rawUrl(item.id)
    officeDlg.downloadUrl = fileApi.downloadUrl(item.id)
    officeDlg.visible = true
  } else if (isText(item)) {
    fileApi.textContent(item.id).then((text) => {
      textDlg.name = item.name
      textDlg.content = text
      textDlg.fileId = item.id
      textDlg.editing = false
      textDlg.editContent = ''
      textDlg.visible = true
    })
  } else {
    ElMessageBox.confirm(`「${item.name}」暂不支持在线预览,是否下载?`, '提示', { type: 'info' })
      .then(() => downloadOne(item))
      .catch(() => {})
  }
}

// ---------- 选择与批量 ----------

function toggleSelect(id: number) {
  if (selection.has(id)) {
    selection.delete(id)
  } else {
    selection.add(id)
  }
}

const selectedIds = () => Array.from(selection)

async function batchMove() {
  const target = await moveDialog.value.open()
  await fileApi.move(selectedIds(), target)
  ElMessage.success('移动成功')
  load()
}

function batchZip() {
  window.open(fileApi.zipUrl(selectedIds()), '_blank')
}

async function batchDelete() {
  await ElMessageBox.confirm(`确定把选中的 ${selection.size} 项移入回收站?`, '删除确认', { type: 'warning' })
  await fileApi.trash(selectedIds())
  ElMessage.success('已移入回收站')
  load()
  refreshSummary()
}

async function batchRestore() {
  for (const id of selectedIds()) {
    await fileApi.restore(id)
  }
  ElMessage.success('已还原')
  load()
}

async function batchPurge() {
  await ElMessageBox.confirm(`彻底删除选中的 ${selection.size} 项?此操作不可恢复!`, '危险操作', { type: 'error' })
  for (const id of selectedIds()) {
    await fileApi.purge(id)
  }
  ElMessage.success('已彻底删除')
  load()
  refreshSummary()
}

// ---------- 右键菜单 ----------

type CtxAction = { key: string; label: string; icon: Component; danger?: boolean; divided?: boolean }

const ctx = reactive({ visible: false, x: 0, y: 0, item: null as FileItem | null })
const ctxRef = ref<HTMLElement>()

const ctxActions = computed<CtxAction[]>(() => {
  const item = ctx.item
  if (!item) {
    // 空白处:文件区提供上传/新建,其余仅刷新
    const acts: CtxAction[] = []
    if (isFileSection.value) {
      acts.push({ key: 'bg-upload', label: '上传文件', icon: Upload })
      acts.push({ key: 'bg-mkdir', label: '新建文件夹', icon: FolderAdd })
    }
    acts.push({ key: 'bg-refresh', label: '刷新', icon: Refresh })
    if (section.value === 'trash' && items.value.length) {
      acts.push({ key: 'bg-empty', label: '清空回收站', icon: Delete, danger: true, divided: true })
    }
    return acts
  }
  if (section.value === 'trash') {
    return [
      { key: 'restore', label: '还原', icon: RefreshLeft },
      { key: 'purge', label: '彻底删除', icon: Delete, danger: true }
    ]
  }
  const acts: CtxAction[] = [{ key: 'open', label: item.isFolder ? '打开' : '预览', icon: View }]
  if (!item.isFolder) {
    acts.push({ key: 'download', label: '下载', icon: Download })
    acts.push({ key: 'share', label: '分享', icon: Share })
  }
  acts.push({ key: 'detail', label: '详情', icon: InfoFilled })
  acts.push({ key: 'rename', label: '重命名', icon: EditPen })
  acts.push({ key: 'move', label: '移动到…', icon: FolderAdd })
  acts.push({ key: 'delete', label: '删除', icon: Delete, danger: true, divided: true })
  return acts
})

function closeCtx() {
  ctx.visible = false
}

/** item 为 null 表示空白处菜单;输入框/弹层内的右键保留浏览器原生菜单。 */
async function openCtx(e: MouseEvent, item: FileItem | null) {
  const target = e.target as HTMLElement | null
  if (!item && target?.closest('input, textarea, [contenteditable="true"], .el-select__wrapper, .el-popper, .el-overlay')) {
    return
  }
  e.preventDefault()
  // 右键未选中的项 → 仅选中它;右键已选中的项 → 保留多选(操作作用于全部选中项)
  if (item && section.value !== 'shares' && !selection.has(item.id)) {
    selection.clear()
    selection.add(item.id)
  }
  ctx.item = item
  ctx.x = e.clientX
  ctx.y = e.clientY
  ctx.visible = true
  // 贴边时回收到视口内
  await nextTick()
  const el = ctxRef.value
  if (el) {
    const r = el.getBoundingClientRect()
    if (r.right > window.innerWidth) ctx.x = Math.max(8, window.innerWidth - r.width - 8)
    if (r.bottom > window.innerHeight) ctx.y = Math.max(8, window.innerHeight - r.height - 8)
  }
}

function ctxDo(key: string) {
  const item = ctx.item
  ctx.visible = false
  if (key === 'bg-upload') { pickFiles(); return }
  if (key === 'bg-mkdir') { mkdir(); return }
  if (key === 'bg-refresh') { load(); return }
  if (key === 'bg-empty') { emptyTrash(); return }
  if (!item) return
  const multi = selection.size > 1 && selection.has(item.id)
  switch (key) {
    case 'open': openItem(item); break
    case 'download': multi ? batchZip() : downloadOne(item); break
    case 'share': openShare(item); break
    case 'detail': showDetail(item); break
    case 'rename': renameItem(item); break
    case 'move': multi ? batchMove() : moveOne(item); break
    case 'delete': multi ? batchDelete() : deleteOne(item); break
    case 'restore': multi ? batchRestore() : restoreOne(item); break
    case 'purge': multi ? batchPurge() : purgeOne(item); break
  }
}

// ---------- 键盘快捷键 ----------

function isTypingTarget(t: EventTarget | null): boolean {
  const el = t as HTMLElement | null
  return !!el?.closest?.('input, textarea, [contenteditable="true"]')
}

/** 有弹层打开时交给弹层自己处理快捷键。 */
function overlayOpen(): boolean {
  return Array.from(document.querySelectorAll<HTMLElement>('.el-overlay, .el-image-viewer__wrapper, .el-drawer'))
    .some((el) => el.style.display !== 'none')
}

function onKeydown(e: KeyboardEvent) {
  if (isTypingTarget(e.target)) return
  if (e.key === 'Escape') {
    if (ctx.visible) { ctx.visible = false; return }
    if (overlayOpen()) return
    if (selection.size) { selection.clear(); return }
    if (searchMode.value) { keyword.value = ''; doSearch() }
    return
  }
  if (overlayOpen() || !isFileSection.value) return
  if ((e.ctrlKey || e.metaKey) && (e.key === 'a' || e.key === 'A')) {
    e.preventDefault()
    items.value.forEach((i: FileItem) => selection.add(i.id))
  } else if (e.key === 'Delete' && selection.size) {
    e.preventDefault()
    batchDelete()
  }
}

// ---------- 单项操作 ----------

function downloadOne(item: FileItem) {
  window.open(fileApi.downloadUrl(item.id), '_blank')
}

async function renameItem(item: FileItem) {
  const { value } = await ElMessageBox.prompt('新的名称', '重命名', {
    inputValue: item.name,
    inputPattern: /^.{1,255}$/,
    inputErrorMessage: '名称不能为空'
  })
  await fileApi.rename(item.id, value.trim())
  ElMessage.success('已重命名')
  load()
}

async function moveOne(item: FileItem) {
  const target = await moveDialog.value.open()
  await fileApi.move([item.id], target)
  ElMessage.success('移动成功')
  load()
}

async function deleteOne(item: FileItem) {
  await ElMessageBox.confirm(`确定把「${item.name}」移入回收站?`, '删除确认', { type: 'warning' })
  await fileApi.trash([item.id])
  ElMessage.success('已移入回收站')
  load()
  refreshSummary()
}

function openShare(item: FileItem) {
  shareDialog.value.open(item.id, item.name)
}

function shareStatusText(status: number): string {
  return { 0: '有效', 1: '已取消', 2: '已过期' }[status] || '未知'
}

function shareStatusType(status: number): string {
  return { 0: 'success', 1: 'info', 2: 'warning' }[status] || 'info'
}

function shareExpiry(s: ShareItem): string {
  if (!s.expireAt) return '永久有效'
  const until = formatDate(s.expireAt).slice(0, 16)
  return s.status === 2 ? `已于 ${until} 过期` : `至 ${until}`
}

function openSharePage(s: ShareItem) {
  window.open(`${location.origin}/s/${s.token}`, '_blank')
}

function copyShare(share: ShareItem) {
  return copyText(`${location.origin}/s/${share.token}`, '链接已复制')
}

async function cancelShare(share: ShareItem) {
  await ElMessageBox.confirm(`取消后「${share.fileName}」的分享链接立即失效,确定?`, '取消分享',
    { type: 'warning' })
  await shareApi.cancel(share.id)
  ElMessage.success('已取消分享')
  load()
}

async function removeShareRecord(share: ShareItem) {
  await shareApi.removeRecord(share.id)
  ElMessage.success('记录已删除')
  load()
}

async function purgeInvalidShares() {
  await ElMessageBox.confirm(
    `将删除全部 ${shareStats.value.invalid} 条已失效(已取消/已过期)的分享记录,此操作不可恢复,确定?`,
    '清理已失效分享', { type: 'warning' })
  const n = await shareApi.purgeInvalid()
  ElMessage.success(`已清理 ${n} 条记录`)
  load()
}

// ---------- 回收站 ----------

async function restoreOne(item: FileItem) {
  await fileApi.restore(item.id)
  ElMessage.success('已还原')
  load()
}

async function purgeOne(item: FileItem) {
  await ElMessageBox.confirm(`彻底删除「${item.name}」?此操作不可恢复!`, '危险操作', { type: 'error' })
  await fileApi.purge(item.id)
  ElMessage.success('已彻底删除')
  load()
  refreshSummary()
}

async function emptyTrash() {
  await ElMessageBox.confirm('清空回收站将彻底删除其中全部文件,不可恢复!', '危险操作', { type: 'error' })
  const r: any = await fileApi.emptyTrash()
  ElMessage.success(`已清空,释放 ${formatSize(r?.freedBytes || 0)}`)
  load()
  refreshSummary()
}

// ---------- 上传 ----------

function pickFiles() {
  fileInput.value?.click()
}

function onPicked(e: Event) {
  const files = (e.target as HTMLInputElement).files
  if (files && files.length) {
    upload.addFiles(Array.from(files), parentId.value)
  }
  ;(e.target as HTMLInputElement).value = ''
}

function onDrop(e: DragEvent) {
  dragging.value = false
  if (!isFileSection.value) return
  const files = e.dataTransfer?.files
  if (files && files.length) {
    upload.addFiles(Array.from(files), parentId.value)
  }
}

// ---------- 其他 ----------

async function mkdir() {
  const { value } = await ElMessageBox.prompt('文件夹名称', '新建文件夹', {
    inputPattern: /^.{1,255}$/,
    inputErrorMessage: '名称不能为空'
  })
  await fileApi.mkdir(parentId.value, value.trim())
  ElMessage.success('已创建')
  load()
}

// ---------- 我的邀请码 ----------

async function openInvites() {
  inviteDlg.visible = true
  inviteDlg.count = 1
  inviteDlg.items = await inviteApi.my()
  inviteDlg.generated = inviteDlg.items.length
}

async function generateInvite() {
  inviteDlg.saving = true
  try {
    const codes = await inviteApi.generate(inviteDlg.count)
    try {
      await navigator.clipboard.writeText(codes.join('\n'))
      ElMessage.success(`已生成 ${codes.length} 个邀请码并复制`)
    } catch {
      ElMessage.success(`已生成 ${codes.length} 个邀请码`)
    }
    inviteDlg.items = await inviteApi.my()
    inviteDlg.generated = inviteDlg.items.length
  } finally {
    inviteDlg.saving = false
  }
}

async function copyText(text: string, msg: string) {
  try {
    await navigator.clipboard.writeText(text)
    ElMessage.success(msg)
  } catch {
    ElMessage.warning('复制失败,请手动选择复制')
  }
}

function logout() {
  auth.logout()
  router.push('/login')
}

// ---------- 文本在线编辑 ----------

function startTextEdit() {
  textDlg.editContent = textDlg.content
  textDlg.editing = true
}

async function saveTextEdit() {
  textDlg.saving = true
  try {
    await fileApi.updateText(textDlg.fileId, textDlg.editContent)
    textDlg.content = textDlg.editContent
    textDlg.editing = false
    ElMessage.success('已保存')
    load()
    refreshSummary()
  } finally {
    textDlg.saving = false
  }
}

// ---------- 修改密码 ----------

async function doChangePassword() {
  if (!pwdDlg.old) {
    ElMessage.warning('请输入原密码')
    return
  }
  if (pwdDlg.next.length < 6) {
    ElMessage.warning('新密码至少 6 位')
    return
  }
  if (pwdDlg.next !== pwdDlg.confirm) {
    ElMessage.warning('两次输入的新密码不一致')
    return
  }
  pwdDlg.saving = true
  try {
    await authApi.changePassword(pwdDlg.old, pwdDlg.next)
    // 服务端已递增令牌版本,旧登录态全部失效,强制重新登录
    ElMessage.success('密码修改成功,请重新登录')
    pwdDlg.visible = false
    pwdDlg.old = pwdDlg.next = pwdDlg.confirm = ''
    await auth.logout()
    router.push('/login')
  } finally {
    pwdDlg.saving = false
  }
}

// ---------- 视频转码 ----------

function videoTag(item: FileItem): string {
  if (item.category !== 'VIDEO' || item.isFolder) return ''
  if (item.transcodeStatus === 3) return '转码版✓'
  if (item.playable === false) {
    return item.transcodeStatus === 1 || item.transcodeStatus === 2
      ? `转码中 ${item.transcodeProgress ?? 0}%`
      : '需转码'
  }
  return ''
}

async function openTranscode(item: FileItem) {
  transDlg.name = item.name
  transDlg.fileId = item.id
  transDlg.visible = true
  stopPoll()
  await refreshTrans()
  if (transDlg.status === 1 || transDlg.status === 2) {
    startPoll()
  }
}

function startPoll() {
  stopPoll()
  transDlg.timer = setInterval(refreshTrans, 3000)
}

function stopPoll() {
  if (transDlg.timer) {
    clearInterval(transDlg.timer)
    transDlg.timer = 0
  }
}

async function refreshTrans() {
  try {
    const s = await fileApi.transcodeStatus(transDlg.fileId)
    transDlg.status = s.status
    transDlg.progress = s.progress ?? 0
    if (s.ready) {
      stopPoll()
      transDlg.visible = false
      videoDlg.name = transDlg.name + '(转码版)'
      videoDlg.url = fileApi.transcodeRawUrl(transDlg.fileId)
      videoDlg.visible = true
      load()
    }
    if (s.status === 4) {
      stopPoll()
    }
  } catch { /* ignore */ }
}

async function startTrans() {
  transDlg.starting = true
  try {
    await fileApi.transcodeStart(transDlg.fileId)
    transDlg.status = 2
    transDlg.progress = 0
    startPoll()
  } finally {
    transDlg.starting = false
  }
}

async function cancelTrans() {
  await fileApi.transcodeCancel(transDlg.fileId)
  stopPoll()
  transDlg.status = 4
  transDlg.progress = 0
}

// ---------- 重复文件 ----------

const dupDlg = reactive({ visible: false, loading: false, groups: [] as Array<{ sha256: string; size: number; items: FileItem[] }> })

async function openDuplicates() {
  sidebarOpen.value = false
  dupDlg.visible = true
  dupDlg.loading = true
  try {
    dupDlg.groups = await fileApi.duplicates()
  } finally {
    dupDlg.loading = false
  }
}

async function trashDuplicate(id: number) {
  await fileApi.trash([id])
  ElMessage.success('已移入回收站')
  await openDuplicates()
  refreshSummary()
}
</script>

<style scoped>
.home { display: flex; height: 100vh; }
.sidebar {
  width: 200px; background: var(--mz-surface-trans); border-right: 1px solid var(--mz-border);
  display: flex; flex-direction: column; padding: 16px 12px; flex-shrink: 0;
}
.brand { font-size: 20px; font-weight: 700; padding: 4px 8px 16px; }
.nav { flex: 1; }
.nav-item {
  padding: 10px 12px; border-radius: 8px; cursor: pointer; font-size: 14px;
  margin-bottom: 2px; transition: background 0.2s, color 0.2s, transform 0.2s;
  position: relative;
}
.nav-item::before {
  content: '';
  position: absolute; left: 0; top: 25%; bottom: 25%; width: 3px;
  border-radius: 2px; background: linear-gradient(180deg, #409eff, #36cfc9);
  opacity: 0; transform: scaleY(0); transition: all 0.25s ease;
}
.nav-item:hover { background: var(--mz-hover-bg); transform: translateX(2px); }
.nav-item.active {
  background: var(--mz-active-bg); color: #409eff; font-weight: 600;
}
.nav-item.active::before { opacity: 1; transform: scaleY(1); }
.ni { margin-right: 8px; }
.storage { padding: 10px 8px 0; border-top: 1px solid var(--mz-border); }

.main { flex: 1; overflow-y: auto; padding: 16px 22px; }
.topbar {
  display: flex; justify-content: space-between; align-items: center; gap: 12px;
  margin-bottom: 14px; flex-wrap: wrap;
}
.tools { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }
.crumb { cursor: pointer; transition: color 0.15s; }
.crumb:hover { color: #409eff; }
.batch-bar {
  background: var(--mz-accent-bg); border: 1px solid var(--mz-accent-border); border-radius: 10px;
  padding: 8px 14px; margin-bottom: 12px; font-size: 13px;
  display: flex; align-items: center; gap: 8px;
  animation: batchIn 0.25s ease backwards;
}
.kbd-hint { margin-left: auto; font-size: 12px; color: var(--mz-text-muted); }

/* 侧边栏存储分布 */
.dist-bar {
  display: flex; height: 6px; border-radius: 3px; overflow: hidden; margin-top: 10px;
  background: var(--mz-border);
}
/* 按占用比例伸展;min-width 保证占比极小的类别也可见 */
.dist-bar span { flex: 0 1 0%; min-width: 4px; transition: flex-grow 0.5s ease; }
.dist-legend {
  display: flex; flex-wrap: wrap; gap: 4px 10px; margin-top: 6px;
  font-size: 11px; color: var(--mz-text-muted);
}
.dist-legend span { display: inline-flex; align-items: center; gap: 4px; }
.dist-legend i { width: 8px; height: 8px; border-radius: 2px; display: inline-block; }

/* 右键菜单 */
.ctx-menu {
  position: fixed; z-index: 3000; min-width: 168px; padding: 4px;
  background: var(--mz-surface-trans); backdrop-filter: blur(12px);
  border: 1px solid var(--mz-border); border-radius: 10px;
  box-shadow: 0 10px 30px rgba(0, 0, 0, 0.14);
}
.ctx-item {
  display: flex; align-items: center; gap: 8px; padding: 8px 10px; border-radius: 6px;
  font-size: 13px; cursor: pointer; color: var(--mz-text); transition: background 0.12s;
}
.ctx-item:hover { background: var(--mz-hover-bg); }
.ctx-item.danger { color: #f56c6c; }
.ctx-item.divided { margin-top: 4px; border-top: 1px solid var(--mz-border); border-radius: 0 0 6px 6px; }
.ctx-enter-active { transition: opacity 0.12s ease, transform 0.12s ease; }
.ctx-leave-active { transition: opacity 0.1s ease; }
.ctx-enter-from { opacity: 0; transform: scale(0.96); transform-origin: top left; }
.ctx-leave-to { opacity: 0; }
.file-table { width: 100%; border-collapse: collapse; font-size: 13px; }
.file-table th, .file-table td {
  text-align: left; padding: 10px 12px; border-bottom: 1px solid var(--mz-border);
}
.file-table th { color: var(--mz-text-muted); font-weight: 500; background: var(--mz-hover-bg); }
.file-table tr:hover td { background: var(--mz-hover-bg); }
.fname .icon { margin-right: 2px; }
.fname:hover { color: #409eff; }
.vtag {
  color: #e6a23c; font-size: 10px; margin-left: 4px;
  border: 1px solid #f3d19e; border-radius: 4px; padding: 0 4px; white-space: nowrap;
}
.file-table tbody tr { transition: background 0.15s; }

/* 我的分享 */
.file-table td { transition: opacity 0.25s; }
.share-panel .fname.link { cursor: pointer; }
.share-panel .sub { font-size: 11px; margin: 2px 0 0 22px; }
.share-panel tr.row-off td { opacity: 0.55; }
.share-panel tr.row-off:hover td { opacity: 0.85; }
.code-chip {
  font-family: ui-monospace, Consolas, monospace; font-size: 12px; letter-spacing: 1px;
  background: var(--mz-hover-bg); border: 1px dashed var(--mz-border); border-radius: 4px;
  padding: 1px 8px; cursor: pointer; transition: color 0.15s, border-color 0.15s, transform 0.15s;
}
.code-chip:hover { color: #409eff; border-color: #409eff; }
.code-chip:active { transform: scale(0.96); }
@keyframes batchIn {
  from { opacity: 0; transform: translateY(-6px); }
  to { opacity: 1; transform: translateY(0); }
}

/* 重复文件 */
.dup-group { margin-bottom: 16px; }
.dup-head {
  font-size: 13px; font-weight: 600; padding: 6px 2px;
  border-bottom: 1px dashed #e4e7ed; margin-bottom: 6px;
}
.dup-size { color: #e6a23c; }

/* 移动端侧边栏 */
.sidebar-mask {
  display: none; position: fixed; inset: 0; background: rgba(0, 0, 0, 0.4);
  z-index: 99; opacity: 0; transition: opacity 0.25s;
}
.sidebar-mask.show { opacity: 1; }

@media (max-width: 768px) {
  .menu-btn { display: inline-flex; }
  .sidebar {
    position: fixed; z-index: 100; left: 0; top: 0; bottom: 0;
    transform: translateX(-100%); transition: transform 0.28s ease;
    box-shadow: 0 0 30px rgba(0, 0, 0, 0.2);
  }
  .sidebar.open { transform: translateX(0); }
  .sidebar-mask.show { display: block; }
  .file-grid { grid-template-columns: repeat(auto-fill, minmax(96px, 1fr)); gap: 10px; }
  .file-card .thumb { width: 52px; height: 52px; font-size: 30px; }
  .main { padding: 12px; }
  .tools { width: 100%; }
  .tools .el-input { width: 100% !important; }
  .upload-panel { width: calc(100vw - 24px); right: 12px; }
  .batch-bar { flex-wrap: wrap; }
}
@media (min-width: 769px) {
  .menu-btn { display: none; }
}
</style>
