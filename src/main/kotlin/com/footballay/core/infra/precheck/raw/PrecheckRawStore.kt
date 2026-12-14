package com.footballay.core.infra.precheck.raw

import software.amazon.awssdk.core.sync.RequestBody
import software.amazon.awssdk.services.s3.S3Client
import software.amazon.awssdk.services.s3.model.GetObjectRequest
import software.amazon.awssdk.services.s3.model.PutObjectRequest

/**
 * pre-check 원문 보관소. DB 용량을 아끼려고 원문은 S3에만 두고 DB에는 키만 남깁니다.
 * 버킷·자격 증명은 기존 Data Quality raw 저장소 설정(`footballay.data-quality.storage`)을 그대로 씁니다.
 */
interface PrecheckRawStore {
    fun put(
        key: String,
        gzip: ByteArray,
    )

    fun get(key: String): ByteArray
}

class S3PrecheckRawStore(
    private val s3Client: S3Client,
    private val bucket: String,
) : PrecheckRawStore {
    override fun put(
        key: String,
        gzip: ByteArray,
    ) {
        s3Client.putObject(
            PutObjectRequest
                .builder()
                .bucket(bucket)
                .key(key)
                .contentType("application/json")
                .contentEncoding("gzip")
                .build(),
            RequestBody.fromBytes(gzip),
        )
    }

    override fun get(key: String): ByteArray =
        s3Client.getObjectAsBytes(GetObjectRequest.builder().bucket(bucket).key(key).build()).asByteArray()
}

/** precheck가 꺼져 있을 때만 쓰입니다. 켜진 상태에서는 설정 단계에서 막힙니다. */
object DisabledPrecheckRawStore : PrecheckRawStore {
    override fun put(
        key: String,
        gzip: ByteArray,
    ): Unit = error("precheck raw store is disabled")

    override fun get(key: String): ByteArray = error("precheck raw store is disabled")
}
