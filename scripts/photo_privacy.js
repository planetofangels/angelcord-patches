    // CloudUpload prepares local attachments before calculating size, hashes, or sending data.
    const privatePhotos = new WeakMap();
    function preparePrivatePhoto(upload) {
        const existing = privatePhotos.get(upload);
        if (existing) return existing.promise;
        if (global.AngelCord.get("stripPhotoLocation", true) !== true) return;
        const item = upload.item || {}, file = item.file || {};
        const mime = String(upload.mimeType || file.type || item.mimeType || "").split(";")[0].trim();
        const name = upload.filename || file.name || item.filename || "";
        if (!/^image\/(?:p?jpeg|jpg)$/i.test(mime) && !/\.jpe?g$/i.test(name)) return;
        const uri = item.uri || file.uri || upload.uri;
        const job = {id:"p" + Date.now().toString(36) + "-" + (++compressCounter), cancelled:false};
        const prepare = async () => {
            if (typeof uri !== "string" || !/^(content|file):\/\//.test(uri))
                throw new Error("Missing local JPEG URI");
            const result = JSON.parse(await nativeCompress("stripPhotoLocation", job.id, uri));
            if (job.cancelled) throw new Error("Upload cancelled");
            if (result.changed === false) {
                privatePhotos.delete(upload);
                return;
            }
            if (result.changed !== true || typeof result.uri !== "string" || !result.uri.startsWith("file://") ||
                !Number.isSafeInteger(result.size) || result.size <= 0)
                throw new Error("Invalid private JPEG result");
            const changes = {uri:result.uri, size:result.size};
            upload.item = Object.assign({}, item, changes);
            if (item.file) upload.item.file = Object.assign({}, file, changes);
            upload._originalMd5 = null;
            upload.currentSize = result.size;
        };
        job.promise = prepare().catch(error => {
            releasePrivatePhoto(upload);
            if (!job.cancelled) showProblem("Couldn't remove photo location",
                tr("The photo wasn't uploaded. Try choosing it again."));
            throw error;
        });
        privatePhotos.set(upload, job);
        return job.promise;
    }

    function instrumentPrivatePhotoUpload(prototype) {
        const upload = prototype.upload;
        if (typeof upload !== "function") return;
        prototype.upload = function () {
            const preparing = preparePrivatePhoto(this);
            if (!preparing) return upload.apply(this, arguments);
            return preparing.then(() => {
                if (!this.isCancelled()) return upload.apply(this, arguments);
            }, error => {
                if (!this.isCancelled()) this.handleError(error);
            });
        };
    }
    function releasePrivatePhoto(upload, cancelInflight) {
        const job = privatePhotos.get(upload);
        if (!job) return;
        privatePhotos.delete(upload);
        if (cancelInflight) job.cancelled = true;
        // On cancellation, wait for the worker to close the file before removing it.
        const cancel = cancelInflight ? nativeCompress("cancel", job.id).catch(() => {}) : Promise.resolve();
        cancel.then(() => job.promise).catch(() => {}).then(() => nativeCompress("release", job.id)).catch(() => {});
    }
