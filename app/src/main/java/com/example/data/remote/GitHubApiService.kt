package com.example.data.remote

import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query

interface GitHubApiService {

  @GET("user")
  suspend fun getAuthenticatedUser(
    @Header("Authorization") authHeader: String,
  ): Response<GitHubUserDto>

  @GET("user/repos")
  suspend fun getUserRepositories(
    @Header("Authorization") authHeader: String,
    @Query("sort") sort: String = "updated",
    @Query("per_page") perPage: Int = 100,
    @Query("affiliation") affiliation: String = "owner,collaborator,organization_member",
  ): Response<List<GitHubRepoDto>>

  @POST("user/repos")
  suspend fun createRepository(
    @Header("Authorization") authHeader: String,
    @Body request: CreateRepoRequest,
  ): Response<GitHubRepoDto>

  @GET("repos/{owner}/{repo}")
  suspend fun getRepository(
    @Header("Authorization") authHeader: String?,
    @Path("owner") owner: String,
    @Path("repo") repo: String,
  ): Response<GitHubRepoDto>

  @GET("repos/{owner}/{repo}/branches")
  suspend fun getBranches(
    @Header("Authorization") authHeader: String?,
    @Path("owner") owner: String,
    @Path("repo") repo: String,
    @Query("per_page") perPage: Int = 50,
  ): Response<List<GitHubBranchDto>>

  @GET("repos/{owner}/{repo}/contents/{path}")
  suspend fun getRepoContents(
    @Header("Authorization") authHeader: String?,
    @Path("owner") owner: String,
    @Path("repo") repo: String,
    @Path("path", encoded = true) path: String,
    @Query("ref") ref: String? = null,
  ): Response<List<GitHubContentItemDto>>

  @GET("repos/{owner}/{repo}/git/ref/heads/{branch}")
  suspend fun getBranchRef(
    @Header("Authorization") authHeader: String,
    @Path("owner") owner: String,
    @Path("repo") repo: String,
    @Path("branch", encoded = true) branch: String,
  ): Response<GitHubRefDto>

  @GET("repos/{owner}/{repo}/git/commits/{commit_sha}")
  suspend fun getCommit(
    @Header("Authorization") authHeader: String,
    @Path("owner") owner: String,
    @Path("repo") repo: String,
    @Path("commit_sha") commitSha: String,
  ): Response<GitHubCommitDetailDto>

  @POST("repos/{owner}/{repo}/git/blobs")
  suspend fun createBlob(
    @Header("Authorization") authHeader: String,
    @Path("owner") owner: String,
    @Path("repo") repo: String,
    @Body request: CreateBlobRequest,
  ): Response<CreateBlobResponse>

  @POST("repos/{owner}/{repo}/git/trees")
  suspend fun createTree(
    @Header("Authorization") authHeader: String,
    @Path("owner") owner: String,
    @Path("repo") repo: String,
    @Body request: CreateTreeRequest,
  ): Response<CreateTreeResponse>

  @POST("repos/{owner}/{repo}/git/commits")
  suspend fun createCommit(
    @Header("Authorization") authHeader: String,
    @Path("owner") owner: String,
    @Path("repo") repo: String,
    @Body request: CreateCommitRequest,
  ): Response<CreateCommitResponse>

  @PATCH("repos/{owner}/{repo}/git/refs/heads/{branch}")
  suspend fun updateRef(
    @Header("Authorization") authHeader: String,
    @Path("owner") owner: String,
    @Path("repo") repo: String,
    @Path("branch", encoded = true) branch: String,
    @Body request: UpdateRefRequest,
  ): Response<GitHubRefDto>

  @PUT("repos/{owner}/{repo}/contents/{path}")
  suspend fun putFileContent(
    @Header("Authorization") authHeader: String,
    @Path("owner") owner: String,
    @Path("repo") repo: String,
    @Path("path", encoded = true) path: String,
    @Body request: PutContentRequest,
  ): Response<PutContentResponse>
}
