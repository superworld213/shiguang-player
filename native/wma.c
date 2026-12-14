// Local ASF / WMA to 44.1 kHz stereo signed 16-bit PCM. All calls per session
// are serialized on its audio thread. No FFmpeg file or network protocols.
#include <jni.h>
#include <unistd.h>
#include <errno.h>
#include <sys/stat.h>
#include <libavformat/avformat.h>
#include <libavcodec/avcodec.h>
#include <libswresample/swresample.h>
#include <libavutil/mem.h>

#define FN(name) Java_org_shiguang_local_Wma_##name
#define SESSION ((Session *)(intptr_t)handle)
#define RATE 44100
typedef struct {
    int fd, index, draining;
    int64_t size, start, discard;
    AVFormatContext *fmt;
    AVIOContext *io;
    AVCodecContext *decoder;
    AVFrame *frame;
    AVPacket *packet;
    SwrContext *swr;
    uint8_t *buf;
    unsigned cap;
    int count, offset;
} Session;

static int read_data(void *p, uint8_t *data, int n) {
    int rc;
    do rc=read(((Session*)p)->fd,data,n); while(rc<0 && errno==EINTR);
    return rc<0?AVERROR(errno):rc?rc:AVERROR_EOF;
}
static int64_t seek_data(void *p,int64_t pos,int whence) {
    Session *s=p;
    if(whence&AVSEEK_SIZE) return s->size;
    off_t r=lseek(s->fd,pos,whence&~AVSEEK_FORCE);
    return r<0?AVERROR(errno):r;
}
static void release(Session *s) {
    if(!s) return;
    av_frame_free(&s->frame);
    av_packet_free(&s->packet);
    avcodec_free_context(&s->decoder);
    avformat_close_input(&s->fmt);
    if(s->io) av_freep(&s->io->buffer);
    avio_context_free(&s->io);
    swr_free(&s->swr);
    av_freep(&s->buf);
    if(s->fd>=0) close(s->fd);
    av_free(s);
}
JNIEXPORT jlong JNICALL FN(open)(JNIEnv *env,jobject o,jint fd) {
    Session *s=av_mallocz(sizeof(*s));
    if(!s) return 0;
    s->fd=dup(fd);
    if(s->fd<0) goto bad;
    s->size=lseek(s->fd,0,SEEK_END);
    if(s->size<=0 || lseek(s->fd,0,SEEK_SET)<0) goto bad;
    s->fmt=avformat_alloc_context();
    if(!s->fmt) goto bad;
    uint8_t *buffer=av_malloc(32768);
    if(!buffer) goto bad;
    s->io=avio_alloc_context(buffer,32768,0,s,read_data,NULL,seek_data);
    if(!s->io){av_free(buffer);goto bad;}
    s->fmt->pb=s->io;
    s->fmt->flags|=AVFMT_FLAG_CUSTOM_IO;
    if(avformat_open_input(&s->fmt,NULL,av_find_input_format("asf"),NULL)<0) goto bad;
    avformat_find_stream_info(s->fmt,NULL);
    const AVCodec *codec=NULL;
    s->index=av_find_best_stream(s->fmt,AVMEDIA_TYPE_AUDIO,-1,-1,&codec,0);
    if(s->index<0 || !codec) goto bad;
    AVStream *st=s->fmt->streams[s->index];
    s->start=st->start_time==AV_NOPTS_VALUE?0:st->start_time;
    s->decoder=avcodec_alloc_context3(codec);
    if(!s->decoder || avcodec_parameters_to_context(s->decoder,st->codecpar)<0) goto bad;
    s->decoder->pkt_timebase=st->time_base;
    if(avcodec_open2(s->decoder,codec,NULL)<0) goto bad;
    AVChannelLayout stereo=AV_CHANNEL_LAYOUT_STEREO;
    if(swr_alloc_set_opts2(&s->swr,&stereo,AV_SAMPLE_FMT_S16,RATE,&s->decoder->ch_layout,
           s->decoder->sample_fmt,s->decoder->sample_rate,0,NULL)<0 || swr_init(s->swr)<0) goto bad;
    s->packet=av_packet_alloc();
    s->frame=av_frame_alloc();
    if(!s->packet || !s->frame) goto bad;
    return (jlong)(intptr_t)s;
bad:
    release(s);return 0;
}
JNIEXPORT jlong JNICALL FN(duration)(JNIEnv *e,jobject o,jlong handle) {
    Session *s=SESSION;
    AVStream *st=s->fmt->streams[s->index];
    if(st->duration>0) return av_rescale_q(st->duration,st->time_base,(AVRational){1,1000});
    return s->fmt->duration>0?s->fmt->duration/1000:0;
}
JNIEXPORT jboolean JNICALL FN(seek)(JNIEnv *e,jobject o,jlong handle,jlong ms) {
    Session *s=SESSION;
    AVStream *st=s->fmt->streams[s->index];
    int64_t pts=av_rescale_q(ms>500?ms-500:0,(AVRational){1,1000},st->time_base)+s->start;
    if(av_seek_frame(s->fmt,s->index,pts,AVSEEK_FLAG_BACKWARD)<0) return JNI_FALSE;
    avcodec_flush_buffers(s->decoder);
    swr_close(s->swr);
    if(swr_init(s->swr)<0) return JNI_FALSE;
    s->draining=s->offset=s->count=0;
    s->discard=ms;
    return JNI_TRUE;
}
static int decode(Session *s) {
    for(;;) {
        int ret=avcodec_receive_frame(s->decoder,s->frame);
        if(ret==AVERROR_EOF) return 0;
        if(ret==AVERROR(EAGAIN)) {
            if(s->draining) return 0;
            do {
                av_packet_unref(s->packet);
                ret=av_read_frame(s->fmt,s->packet);
            } while(ret>=0 && s->packet->stream_index!=s->index);
            if(ret<0) {
                if(ret!=AVERROR_EOF) return -1;
                s->draining=1;
            }
            ret=avcodec_send_packet(s->decoder,s->draining?NULL:s->packet);
            if(ret<0 && ret!=AVERROR_EOF) return -1;
            continue;
        }
        if(ret<0) return -1;
        AVFrame *f=s->frame;
        int n=swr_get_out_samples(s->swr,f->nb_samples);
        if(n<1 || n>4000000) return -1;
        av_fast_malloc(&s->buf,&s->cap,n*4);
        if(!s->buf) return -1;
        int converted=swr_convert(s->swr,&s->buf,n,(const uint8_t **)f->extended_data,f->nb_samples);
        if(converted<0) return -1;
        int skip=0;
        if(s->discard>0 && f->best_effort_timestamp!=AV_NOPTS_VALUE) {
            int64_t at=av_rescale_q(f->best_effort_timestamp-s->start,s->fmt->streams[s->index]->time_base,(AVRational){1,1000});
            int64_t delta=av_rescale(s->discard-at,RATE,1000);
            skip=delta<=0?0:delta>=converted?converted:(int)delta;
        }
        av_frame_unref(f);
        if(skip>=converted) continue;
        s->discard=0;
        s->count=converted*4;
        s->offset=skip*4;
        return 1;
    }
}
JNIEXPORT jint JNICALL FN(read)(JNIEnv *e,jobject o,jlong handle,jbyteArray out) {
    Session *s=SESSION;
    if(s->offset==s->count) {
        int r=decode(s);
        if(r<=0)return r;
    }
    int n=(*e)->GetArrayLength(e,out);
    if(n>s->count-s->offset)n=s->count-s->offset;
    (*e)->SetByteArrayRegion(e,out,0,n,(const jbyte*)s->buf+s->offset);
    s->offset+=n;
    return n;
}
JNIEXPORT void JNICALL FN(close)(JNIEnv *e,jobject o,jlong handle) { release(SESSION); }
