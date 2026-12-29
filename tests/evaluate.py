"""Evaluate EuRoC position estimates in metres, with rigid alignment only."""
import sys
import numpy as np

truth = np.loadtxt(sys.argv[1]+"/state_groundtruth_estimate0/data.csv", delimiter=",", usecols=(0,1,2,3))
traj = np.loadtxt(sys.argv[2], delimiter=",")
mask = (traj[:,1] == 1) & (traj[:,0] >= truth[0,0]) & (traj[:,0] <= truth[-1,0])
t = traj[mask,0]
p = traj[mask,3:6]
q = np.column_stack([np.interp(t, truth[:,0], truth[:,i]) for i in (1,2,3)])
p -= p.mean(axis=0)
q -= q.mean(axis=0)
u, _, vt = np.linalg.svd(p.T @ q)
rot = u @ np.diag([1,1,np.linalg.det(u @ vt)]) @ vt
error = np.linalg.norm(p @ rot - q, axis=1)
print("frames",len(traj),"valid",int(traj[:,1].sum()),"matched",len(t),
      "first_s",(t[0]-traj[0,0])*1e-9,"max_gap_s",np.diff(t).max()*1e-9)
print("SE3 aligned RMSE_m",np.sqrt(np.mean(error**2)),"p95_m",np.percentile(error,95),
      "max_m",error.max(),"GT_path_m",np.linalg.norm(np.diff(q,axis=0),axis=1).sum())
