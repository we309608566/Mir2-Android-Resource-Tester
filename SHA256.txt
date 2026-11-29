   // ---------- 内部任务类（精简稳定版）----------
    private static class TaskRunnable implements Runnable {
        private final WeakReference<加密线程池Impl> outerRef;
        private final int taskId;
        private final int index;
        private final String type;
        private final String extra;
        private final String srcPath;
        private final String destPath;
        private final String password;
        private final boolean isBatch;

        TaskRunnable(WeakReference<加密线程池Impl> outerRef, int taskId, int index, String type, String extra,
                     String srcPath, String destPath, String password, boolean isBatch) {
            this.outerRef = outerRef;
            this.taskId = taskId;
            this.index = index;
            this.type = type;
            this.extra = extra;
            this.srcPath = srcPath;
            this.destPath = destPath;
            this.password = password;
            this.isBatch = isBatch;
        }

        @Override
        public void run() {
            加密线程池Impl outer = outerRef.get();
            if (outer == null || outer.isDestroyed) return;

            // 暂停检查
            synchronized (outer.pauseLock) {
                while (outer.paused && !outer.isDestroyed) {
                    try {
                        outer.pauseLock.wait();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                }
            }

            boolean success = false;
            String message = "";
            long fileSize = 0;
            try {
                // 调用精简版的加密处理
                fileSize = processFile(outer);
                success = true;
                message = "操作成功";
            } catch (Throwable t) {
                Log.e(TAG, "任务异常", t);
                success = false;
                message = t.getMessage();
                if (message == null) message = t.getClass().getSimpleName();
                // 删除可能的不完整目标文件
                try {
                    new File(destPath).delete();
                } catch (Exception ignored) {}
            } finally {
                if (outer != null) {
                    outer.taskFutureMap.remove(taskId);
                    if (isBatch) {
                        if (success) {
                            outer.batchSuccess.incrementAndGet();
                        } else {
                            outer.batchFail.incrementAndGet();
                        }
                        final int total = outer.batchTotal.get();
                        final int succ = outer.batchSuccess.get();
                        final int fail = outer.batchFail.get();
                        outer.postBatchComplete(index, type, extra, success, message, fileSize, total, succ, fail);
                        if (outer.batchLatch != null) {
                            outer.batchLatch.countDown();
                        }
                    } else {
                        outer.postSingleComplete(taskId, index, type, extra, success, message, fileSize);
                    }
                }
            }
        }

        // 精简版文件处理（与早期成功版本一致）
        private long processFile(加密线程池Impl outer) throws Exception {
            File srcFile = new File(srcPath);
            File destFile = new File(destPath);

            if (!srcFile.exists()) {
                throw new IOException("源文件不存在");
            }

            File parent = destFile.getParentFile();
            if (parent != null && !parent.exists() && !parent.mkdirs()) {
                throw new IOException("无法创建目标目录");
            }

            long fileSize = srcFile.length();
            if (fileSize == 0) {
                destFile.createNewFile();
                return fileSize;
            }

            // 生成密钥种子
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] hash = md.digest(password.getBytes("UTF-8"));
            long seed = 0;
            for (int i = 0; i < 8; i++) {
                seed = (seed << 8) | (hash[i] & 0xFF);
            }
            Random random = new Random(seed);

            long processed = 0;
            long lastProgressTime = 0;

            try (InputStream in = new BufferedInputStream(new FileInputStream(srcFile));
                 OutputStream out = new BufferedOutputStream(new FileOutputStream(destFile))) {

                byte[] buffer = new byte[BUFFER_SIZE];
                int bytesRead;

                while ((bytesRead = in.read(buffer)) != -1) {
                    if (Thread.currentThread().isInterrupted() || outer.isDestroyed) {
                        throw new InterruptedException("任务被取消");
                    }

                    byte[] mask = new byte[bytesRead];
                    random.nextBytes(mask);
                    for (int i = 0; i < bytesRead; i++) {
                        buffer[i] ^= mask[i];
                    }
                    out.write(buffer, 0, bytesRead);
                    processed += bytesRead;

                    long now = System.currentTimeMillis();
                    if (now - lastProgressTime >= MIN_PROGRESS_INTERVAL || processed == fileSize) {
                        lastProgressTime = now;
                        int progress = (int) (processed * 100 / fileSize);
                        if (isBatch) {
                            outer.postBatchProgress(index, type, extra, progress, fileSize,
                                    outer.batchTotal.get(), outer.batchSuccess.get(), outer.batchFail.get());
                        } else {
                            outer.postSingleProgress(taskId, index, type, extra, progress, fileSize, "");
                        }
                    }
                }
                out.flush();

                if (processed != fileSize) {
                    throw new IOException("文件处理不完整");
                }
                if (destFile.length() != fileSize) {
                    throw new IOException("目标文件大小不匹配");
                }
            }
            return fileSize;
        }
    }

    // ---------- 事件发送辅助方法（与之前相同）----------
    private void postSingleProgress(final int taskId, final int index, final String type, final String extra,
                                    final int progress, final long fileSize, final String msg) {
        uiHandler.post(new Runnable() {
            @Override
            public void run() {
                if (!isDestroyed) {
                    EventDispatcher.dispatchEvent(加密线程池Impl.this, "单任务进度", taskId, index, type, extra, progress, fileSize, msg);
                }
            }
        });
    }

    private void postSingleComplete(final int taskId, final int index, final String type, final String extra,
                                    final boolean success, final String msg, final long fileSize) {
        uiHandler.post(new Runnable() {
            @Override
            public void run() {
                if (!isDestroyed) {
                    EventDispatcher.dispatchEvent(加密线程池Impl.this, "单任务完成", taskId, index, type, extra, success, msg, fileSize);
                }
            }
        });
    }

    private void postBatchStart(final int index, final String type, final String extra, final String src, final String dest,
                                final long size, final int total, final int success, final int fail) {
        uiHandler.post(new Runnable() {
            @Override
            public void run() {
                if (!isDestroyed) {
                    EventDispatcher.dispatchEvent(加密线程池Impl.this, "文件开始处理", index, type, extra, src, dest, size, total, success, fail);
                }
            }
        });
    }

    private void postBatchProgress(final int index, final String type, final String extra, final int progress,
                                   final long size, final int total, final int success, final int fail) {
        uiHandler.post(new Runnable() {
            @Override
            public void run() {
                if (!isDestroyed) {
                    EventDispatcher.dispatchEvent(加密线程池Impl.this, "文件处理进度", index, type, extra, progress, size, total, success, fail);
                }
            }
        });
    }

    private void postBatchComplete(final int index, final String type, final String extra, final boolean success,
                                   final String msg, final long size, final int total, final int succ, final int fail) {
        uiHandler.post(new Runnable() {
            @Override
            public void run() {
                if (!isDestroyed) {
                    EventDispatcher.dispatchEvent(加密线程池Impl.this, "文件处理完成", index, type, extra, success, msg, size, total, succ, fail);
                }
            }
        });
    }

    private void postAllComplete(final int total, final int success, final int fail) {
        uiHandler.post(new Runnable() {
            @Override
            public void run() {
                if (!isDestroyed) {
                    EventDispatcher.dispatchEvent(加密线程池Impl.this, "全部处理完成", total, success, fail);
                }
            }
        });
    }

    // 事件空实现（必须）
    @Override public void 单任务进度(int 任务ID, int 索引, String 类型, String 备用文本, int 进度, long 文件大小, String 消息) { }
    @Override public void 单任务完成(int 任务ID, int 索引, String 类型, String 备用文本, boolean 成功, String 消息, long 文件大小) { }
    @Override public void 文件找到(int 索引, String 源文件, long 文件大小, boolean 是加密) { }
    @Override public void 扫描完成(int 总数, boolean 是加密) { }
    @Override public void 文件开始处理(int 索引, String 类型, String 备用文本, String 源文件, String 目标文件, long 文件大小, int 任务总数, int 成功数, int 失败数) { }
    @Override public void 文件处理进度(int 索引, String 类型, String 备用文本, int 进度, long 文件大小, int 任务总数, int 成功数, int 失败数) { }
    @Override public void 文件处理完成(int 索引, String 类型, String 备用文本, boolean 成功, String 消息, long 文件大小, int 任务总数, int 成功数, int 失败数) { }
    @Override public void 全部处理完成(int 任务总数, int 成功数, int 失败数) { }
}