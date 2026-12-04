<!-- 默认消息列表页 -->
<script setup lang="ts">
import { ref } from 'vue';
import ChatSender from '@/components/ChatSender/index.vue';
import WelecomeText from '@/components/WelecomeText/index.vue';
import { useUserStore } from '@/stores';
import { useFilesStore } from '@/stores/modules/files';
import { useSessionStore } from '@/stores/modules/session';

const userStore = useUserStore();
const sessionStore = useSessionStore();
const filesStore = useFilesStore();

const senderValue = ref('');
const senderRef = ref<InstanceType<typeof ChatSender> | null>(null);
const creatingDocumentSession = ref(false);

async function handleDocumentSelected(file: File) {
  if (creatingDocumentSession.value)
    return;
  creatingDocumentSession.value = true;
  try {
    await sessionStore.createSessionList({
      userId: userStore.userInfo?.userId as number,
      sessionContent: `已上传文档：${file.name}`,
      sessionTitle: file.name.replace(/\.(pdf|doc|docx)$/i, '').slice(0, 20),
      remark: '文档多模态解析',
    });
  }
  finally {
    creatingDocumentSession.value = false;
  }
}

async function handleSubmit(content: string) {
  localStorage.setItem('chatContent', content);

  senderValue.value = '';
  await sessionStore.createSessionList({
    userId: userStore.userInfo?.userId as number,
    sessionContent: content,
    sessionTitle: content.slice(0, 10),
    remark: content.slice(0, 10),
  });
}
</script>

<template>
  <div class="chat-defaul-wrap">
    <WelecomeText />
    <ChatSender
      ref="senderRef"
      v-model="senderValue"
      :submit-disabled="creatingDocumentSession || filesStore.documentStatus === 'uploading'"
      :attachment-disabled="creatingDocumentSession || filesStore.documentStatus === 'uploading'"
      submit-disabled-reason="文档正在解析，解析完成后即可发送"
      @document-selected="handleDocumentSelected"
      @submit="handleSubmit"
    />
  </div>
</template>

<style scoped lang="scss">
.chat-defaul-wrap {
  position: relative;
  display: flex;
  flex-direction: column;
  align-items: center;
  width: 100%;
  max-width: 800px;
  min-height: 450px;
}
</style>
